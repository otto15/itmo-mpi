package com.drakkar.erp.resources;

import com.drakkar.erp.access.AuthenticatedUser;
import com.drakkar.erp.audit.AuditLog;
import com.drakkar.erp.dto.ApiModels;
import com.drakkar.erp.infrastructure.DatabaseClock;
import com.drakkar.erp.infrastructure.TransactionSupport;
import com.drakkar.erp.shared.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class FleetStockService implements FleetStockApi {
    private final StockDao stock;
    private final ReservationDao reservations;
    private final FleetDao fleet;
    private final TransactionSupport transactions;
    private final DatabaseClock clock;
    private final AuditLog audit;

    public FleetStockService(StockDao stock, ReservationDao reservations, FleetDao fleet,
                             TransactionSupport transactions, DatabaseClock clock, AuditLog audit) {
        this.stock = stock;
        this.reservations = reservations;
        this.fleet = fleet;
        this.transactions = transactions;
        this.clock = clock;
        this.audit = audit;
    }

    @Override
    public void lockStock(Long settlementId) {
        stock.lockStock(settlementId);
    }

    @Override
    public FleetStockStatus inspect(ResourceInspection query) {
        Map<String, Integer> available = new HashMap<>();
        for (ResourceAmount need : query.needs()) {
            available.put(need.resource(), available(query.settlementId(), need.resource(), query.at()));
        }
        Map<String, Integer> reserved = query.expeditionId() == null
                ? Map.of()
                : reservations.expeditionReserved(query.expeditionId(), query.at());
        return new FleetStockStatus(
                fleet.shipFacts(query.settlementId(), query.expeditionId(), query.shipIds()),
                reserved,
                available);
    }

    @Override
    public void consume(ConsumeSupplies command) {
        for (ResourceAmount need : command.needs()) {
            if (!stock.deduct(command.settlementId(), need.resource(), need.quantity())) {
                throw DomainException.conflict("INSUFFICIENT_STOCK", "Недостаточно ресурса " + need.resource());
            }
        }
        reservations.consumeExpedition(command.expeditionId(), command.at());
    }

    @Override
    public void receive(Long settlementId, List<ResourceAmount> amounts) {
        amounts.forEach(amount -> stock.add(settlementId, amount.resource(), amount.quantity()));
    }

    @Override
    public Long reserveForExpedition(Long settlementId, Long expeditionId, Long userId, List<ResourceAmount> needs,
                                     Instant at, Instant expiresAt) {
        reservations.releaseExpedition(expeditionId, at);
        for (ResourceAmount need : needs) {
            if (available(settlementId, need.resource(), at) < need.quantity()) {
                throw DomainException.conflict("INSUFFICIENT_STOCK", "Недостаточно свободного ресурса " + need.resource());
            }
        }
        Long id = reservations.reserve(settlementId, expeditionId, userId, at, expiresAt);
        needs.forEach(need -> reservations.addItem(id, need));
        return id;
    }

    @Override
    public void releaseExpedition(Long expeditionId, Instant at) {
        reservations.releaseExpedition(expeditionId, at);
    }

    @Override
    public Instant activeExpeditionReserveExpiry(Long expeditionId, Instant at) {
        return reservations.activeExpeditionExpiry(expeditionId, at);
    }

    @Override
    public List<ReservationInfo> expeditionReservations(Long expeditionId, Instant at) {
        return reservations.reservations(expeditionId, at);
    }

    @Override
    public List<ExpiredReservation> expiredReservations() {
        return reservations.expired();
    }

    @Override
    public boolean expire(Long reservationId, Instant at) {
        return reservations.expire(reservationId, at);
    }

    @Override
    public boolean lockReadyShip(Long settlementId, Long shipId) {
        return fleet.lockReadyShip(settlementId, shipId);
    }

    @Override
    public ShipOrder orderShip(Long settlementId, Long expeditionId, String shipName, String shipTypeCode,
                               Long requestedBy) {
        String typeCode = shipTypeCode.trim().toUpperCase(Locale.ROOT);
        ShipTypeDefinition type = fleet.findShipType(typeCode);
        if (type == null) {
            throw DomainException.notFound("Тип корабля");
        }
        String name = shipName.trim();
        if (fleet.shipNameExists(settlementId, name)) {
            throw DomainException.conflict("SHIP_NAME_ALREADY_EXISTS", "Корабль с таким именем уже существует");
        }
        Long shipId = fleet.createShip(settlementId, name, type.code());
        fleet.snapshotTypeRequirements(shipId, type.code());
        Long requestId = fleet.createBuildRequest(settlementId, expeditionId, type.code(), shipId, requestedBy);
        return new ShipOrder(shipId, requestId, name, type.capacity());
    }

    @Override
    public void detachOrder(Long settlementId, Long expeditionId, Long shipId) {
        fleet.detachBuildRequest(settlementId, expeditionId, shipId);
    }

    @Override
    public List<ShipCard> ships(Long settlementId, Instant at) {
        return fleet.ships(settlementId).stream()
                .map(row -> new ShipCard(
                        row.id(), row.name(), row.typeCode(), row.typeName(), row.capacity(), row.stage(),
                        row.blessed(), row.version(), row.available(), row.expeditionId(), row.expeditionName(),
                        row.requestStatus(),
                        fleet.stageRequirements(row.id(), row.stage()).stream()
                                .map(need -> new ShipCard.StageNeed(need.resource(), need.quantity(),
                                        available(settlementId, need.resource(), at)
                                                + reservations.ownStageReserved(row.id(), row.stage(), need.resource(), at)))
                                .toList()))
                .toList();
    }

    @Override
    public List<ShipTypeCard> shipTypes() {
        return fleet.shipTypes().stream()
                .map(type -> new ShipTypeCard(type.code(), type.name(), type.capacity(), fleet.recipe(type.code())))
                .toList();
    }

    @Override
    public List<StockLevel> stock(Long settlementId, Instant at) {
        return stock.stock(settlementId).stream()
                .map(row -> {
                    int reserved = reservations.reserved(settlementId, row.resource(), at);
                    return new StockLevel(row.resource(), row.quantity(), row.version(), reserved, row.quantity() - reserved);
                })
                .toList();
    }

    @Override
    @Transactional
    public void updateStock(AuthenticatedUser actor, String resource, ApiModels.StockUpdateRequest request) {
        String code = resource.trim().toUpperCase(Locale.ROOT);
        if (!code.matches("[A-Z][A-Z0-9_]{0,31}")) {
            throw DomainException.invalid("INVALID_RESOURCE", "Код ресурса: латинские буквы, цифры и подчёркивание, до 32 символов");
        }
        transactions.lockSettlement(actor.settlementId());
        stock.lockStock(actor.settlementId());
        Instant at = clock.now();
        StockDao.StockRow current = stock.lockRow(actor.settlementId(), code);
        if (current == null) {
            if (request.expectedVersion() != null) {
                throw DomainException.conflict("STALE_STOCK", "Позиция склада изменилась: обновите остатки");
            }
            stock.insert(actor.settlementId(), code, request.quantity());
        } else {
            if (request.expectedVersion() == null || current.version() != request.expectedVersion()) {
                throw DomainException.conflict("STALE_STOCK", "Остаток уже изменён: показан актуальный остаток");
            }
            int reserved = reservations.reserved(actor.settlementId(), code, at);
            if (request.quantity() < reserved) {
                throw DomainException.conflict("STOCK_BELOW_RESERVED",
                        "Остаток не может быть меньше количества в действующих резервах: " + reserved);
            }
            stock.set(actor.settlementId(), code, request.quantity(), current.version());
        }
        Map<String, Object> details = new HashMap<>();
        details.put("resource", code);
        details.put("from", current == null ? 0 : current.quantity());
        details.put("to", request.quantity());
        details.put("result", "APPLIED");
        audit.append(actor, "STOCK_UPDATED", "STOCK", actor.settlementId(), details);
    }

    int available(Long settlementId, String resource, Instant at) {
        return stock.quantity(settlementId, resource) - reservations.reserved(settlementId, resource, at);
    }
}
