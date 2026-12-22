package com.drakkar.erp.expedition;

import com.drakkar.erp.access.AuthenticatedUser;
import com.drakkar.erp.access.Role;
import com.drakkar.erp.audit.AuditLog;
import com.drakkar.erp.dto.ApiModels;
import com.drakkar.erp.infrastructure.DatabaseClock;
import com.drakkar.erp.infrastructure.TransactionSupport;
import com.drakkar.erp.resources.ExpiredReservation;
import com.drakkar.erp.resources.FleetStockApi;
import com.drakkar.erp.resources.FleetStockStatus;
import com.drakkar.erp.resources.ResourceAmount;
import com.drakkar.erp.resources.ResourceInspection;
import com.drakkar.erp.resources.ShipOrder;
import com.drakkar.erp.resources.StockLevel;
import com.drakkar.erp.shared.DomainException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class PreparationService implements PreparationCommands {
    private final ExpeditionDao dao;
    private final CrewDao crew;
    private final FleetStockApi stock;
    private final AuditLog audit;
    private final TransactionSupport transactions;
    private final DatabaseClock clock;
    private final Duration ttl;

    public PreparationService(ExpeditionDao dao, CrewDao crew, FleetStockApi stock, AuditLog audit,
                              TransactionSupport transactions, DatabaseClock clock,
                              @Value("${drakkar.reservations.ttl}") Duration ttl) {
        if (ttl.isNegative() || ttl.isZero()) throw new IllegalArgumentException("Reservation TTL must be positive");
        this.dao = dao;
        this.crew = crew;
        this.stock = stock;
        this.audit = audit;
        this.transactions = transactions;
        this.clock = clock;
        this.ttl = ttl;
    }

    @Override
    @Transactional
    public void savePlan(AuthenticatedUser actor, Long expeditionId, ApiModels.PreparationRequest request) {
        if (actor.role() != Role.JARL && request.resources() != null) {
            throw DomainException.forbidden("Припасы похода задаёт Ярл");
        }
        lockPreparation(actor, expeditionId, request.expectedVersion());
        List<RoutePoint> route = request.route().stream()
                .map(point -> new RoutePoint(point.name().trim(), point.distanceKm()))
                .toList();
        if (!RouteRules.isComplete(route)) {
            throw DomainException.conflict("INVALID_ROUTE",
                    "У первой точки расстояние 0, у следующих — расстояние от предыдущей точки; название обязательно");
        }
        dao.replaceRoute(expeditionId, route);

        boolean suppliesChanged = false;
        if (request.resources() != null) {
            List<ResourceAmount> needs = request.resources().stream()
                    .map(item -> new ResourceAmount(item.resource().trim(), item.quantity()))
                    .sorted(Comparator.comparing(ResourceAmount::resource))
                    .toList();
            Set<String> known = stock.stock(actor.settlementId(), clock.now()).stream()
                    .map(StockLevel::resource)
                    .collect(Collectors.toSet());
            if (needs.stream().anyMatch(need -> !known.contains(need.resource()))
                    || needs.stream().map(ResourceAmount::resource).distinct().count() != needs.size()) {
                throw DomainException.conflict("INVALID_SUPPLIES", "Укажите каждый ресурс склада один раз");
            }
            suppliesChanged = !needs.equals(dao.requirements(expeditionId));
            if (suppliesChanged) {
                stock.releaseExpedition(expeditionId, clock.now());
                dao.replaceRequirements(expeditionId, needs);
            }
        }
        dao.bumpVersion(expeditionId);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("routePoints", route.size());
        details.put("distanceKm", route.stream().mapToInt(RoutePoint::distanceKm).sum());
        details.put("suppliesChanged", suppliesChanged);
        details.put("result", "APPLIED");
        audit.append(actor, request.resources() == null ? "ROUTE_UPDATED" : "PREPARATION_UPDATED",
                "EXPEDITION", expeditionId, details);
    }

    @Override
    @Transactional
    public Long reserve(AuthenticatedUser actor, Long expeditionId, ApiModels.ReserveRequest request) {
        lockPreparation(actor, expeditionId, request.expectedVersion());
        stock.lockStock(actor.settlementId());
        Instant at = clock.now();
        List<ResourceAmount> needs = dao.requirements(expeditionId);
        if (needs.isEmpty()) {
            throw DomainException.conflict("SUPPLIES_REQUIRED", "Сначала укажите припасы");
        }
        Instant currentExpiry = stock.activeExpeditionReserveExpiry(expeditionId, at);
        Instant expiresAt = (currentExpiry == null ? at : currentExpiry).plus(ttl);
        Long reservationId = stock.reserveForExpedition(actor.settlementId(), expeditionId, actor.id(), needs, at, expiresAt);
        dao.bumpVersion(expeditionId);
        audit.append(actor, "RESOURCES_RESERVED", "EXPEDITION", expeditionId, Map.of(
                "reservationId", reservationId,
                "expiresAt", expiresAt.toString(),
                "to", "ACTIVE",
                "result", "APPLIED"));
        return reservationId;
    }

    @Override
    @Transactional
    public void assignShip(AuthenticatedUser actor, Long expeditionId, Long shipId) {
        transactions.lockSettlement(actor.settlementId());
        requirePreparation(actor.settlementId(), expeditionId);
        if (!stock.lockReadyShip(actor.settlementId(), shipId)) {
            throw DomainException.conflict("SHIP_NOT_READY", "Выбранный корабль ещё не готов");
        }
        if (dao.activeExpeditionForShip(shipId) != null) {
            throw DomainException.conflict("SHIP_ALREADY_ASSIGNED", "Корабль уже назначен в активный поход");
        }
        dao.addShip(expeditionId, shipId);
        dao.bumpVersion(expeditionId);
        audit.append(actor, "SHIP_ASSIGNED", "EXPEDITION", expeditionId, Map.of("shipId", shipId, "result", "APPLIED"));
    }

    @Override
    @Transactional
    public void removeShip(AuthenticatedUser actor, Long expeditionId, Long shipId) {
        transactions.lockSettlement(actor.settlementId());
        requirePreparation(actor.settlementId(), expeditionId);
        if (!dao.removeShip(expeditionId, shipId)) {
            throw DomainException.notFound("Корабль во флоте похода");
        }
        stock.detachOrder(actor.settlementId(), expeditionId, shipId);
        dao.bumpVersion(expeditionId);
        audit.append(actor, "SHIP_REMOVED", "EXPEDITION", expeditionId, Map.of("shipId", shipId, "result", "APPLIED"));
    }

    @Override
    @Transactional
    public Long requestShip(AuthenticatedUser actor, Long expeditionId, ApiModels.RequestShipRequest request) {
        transactions.lockSettlement(actor.settlementId());
        requirePreparation(actor.settlementId(), expeditionId);
        FleetStockStatus fleet = stock.inspect(new ResourceInspection(
                actor.settlementId(), expeditionId, dao.shipIds(expeditionId), List.of(), clock.now()));
        if (crew.crewCounts(expeditionId).invited() - fleet.plannedCapacity() <= 0) {
            throw DomainException.conflict("FLEET_CAPACITY_SUFFICIENT", "Плановая вместимость флота уже набрана");
        }
        ShipOrder order = stock.orderShip(actor.settlementId(), expeditionId, request.shipName(),
                request.shipTypeCode(), actor.id());
        dao.addShip(expeditionId, order.shipId());
        dao.bumpVersion(expeditionId);
        audit.append(actor, "SHIP_BUILD_REQUESTED", "EXPEDITION", expeditionId, Map.of(
                "requestId", order.requestId(),
                "shipName", order.shipName(),
                "capacity", order.capacity(),
                "result", "APPLIED"));
        return order.requestId();
    }

    @Override
    @Transactional
    public void expireReservation(ExpiredReservation candidate) {
        transactions.lockSettlement(candidate.settlementId());
        stock.lockStock(candidate.settlementId());
        Instant at = clock.now();
        if (stock.expire(candidate.id(), at)) {
            if (candidate.expeditionId() != null) {
                dao.bumpVersion(candidate.expeditionId());
            }
            audit.appendSystem(candidate.settlementId(), "RESERVATION_EXPIRED",
                    candidate.expeditionId() == null ? "SHIP" : "EXPEDITION",
                    candidate.expeditionId() == null ? candidate.shipId() : candidate.expeditionId(),
                    Map.of("reservationId", candidate.id(), "from", "ACTIVE", "to", "RELEASED", "result", "APPLIED"));
        }
    }

    private void lockPreparation(AuthenticatedUser actor, Long expeditionId, int expectedVersion) {
        transactions.lockSettlement(actor.settlementId());
        ExpeditionState state = dao.findState(actor.settlementId(), expeditionId, true);
        if (state == null) throw DomainException.notFound("Поход");
        if (!state.isInPreparation())
            throw DomainException.conflict("EXPEDITION_NOT_IN_PREPARATION", "Поход уже не находится в подготовке");
        if (state.version() != expectedVersion)
            throw DomainException.conflict("STALE_EXPEDITION", "Данные похода устарели");
    }

    private void requirePreparation(Long settlementId, Long expeditionId) {
        ExpeditionState state = dao.findState(settlementId, expeditionId, true);
        if (state == null) {
            throw DomainException.notFound("Поход");
        }
        if (!state.isInPreparation()) {
            throw DomainException.conflict("EXPEDITION_NOT_IN_PREPARATION", "Флот можно менять только на этапе подготовки");
        }
    }
}
