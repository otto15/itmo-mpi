package com.drakkar.erp.screen;

import com.drakkar.erp.access.AuthenticatedUser;
import com.drakkar.erp.access.Role;
import com.drakkar.erp.audit.AuditLog;
import com.drakkar.erp.demo.DemoResetService;
import com.drakkar.erp.dto.ApiModels;
import com.drakkar.erp.expedition.CrewDao;
import com.drakkar.erp.expedition.ExpeditionDao;
import com.drakkar.erp.expedition.ExpeditionQueries;
import com.drakkar.erp.expedition.PreparationDetails;
import com.drakkar.erp.infrastructure.DatabaseClock;
import com.drakkar.erp.resources.FleetStockApi;
import com.drakkar.erp.resources.ResourceAmount;
import com.drakkar.erp.resources.ShipCard;
import com.drakkar.erp.resources.ShipTypeCard;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class DemoQueryService {
    private static final List<String> STAGE_NAMES = List.of(
            "Заготовка леса",
            "Сборка каркаса",
            "Обшивка корпуса",
            "Оснастка и благословение",
            "Готов к спуску"
    );
    private static final Set<String> CONSTRUCTION_RESOURCES = Set.of("WOOD", "CLOTH", "RESIN");

    private final ExpeditionQueries expeditions;
    private final FleetStockApi fleetStock;
    private final AuditLog audit;
    private final DatabaseClock clock;
    private final ObjectMapper json;

    public DemoQueryService(ExpeditionQueries expeditions, FleetStockApi fleetStock, AuditLog audit,
                            DatabaseClock clock, ObjectMapper json) {
        this.expeditions = expeditions;
        this.fleetStock = fleetStock;
        this.audit = audit;
        this.clock = clock;
        this.json = json;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ApiModels.DemoState state(AuthenticatedUser actor) {
        Long settlementId = actor.settlementId();
        Instant at = clock.now();
        return switch (actor.role()) {
            case JARL -> new ApiModels.DemoState(
                    expeditionViews(actor, at), crewViews(settlementId), availableUsers(settlementId),
                    ships(settlementId, at), shipTypes(), stock(settlementId, at), allocations(settlementId),
                    actor.settlementName(), DemoResetService.DEFAULT_SETTLEMENT_ID.equals(settlementId));
            case NAVIGATOR -> new ApiModels.DemoState(
                    expeditionViews(actor, at), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                    actor.settlementName(), false);
            case WARRIOR -> warriorState(actor, at);
            case SHIPBUILDER -> shipbuilderState(actor, at);
            case PRIEST -> priestState(actor, at);
            case VILLAGER -> new ApiModels.DemoState(
                    List.of(), List.of(), List.of(), List.of(), List.of(), stock(settlementId, at), List.of(),
                    actor.settlementName(), false);
        };
    }

    public List<ApiModels.ExpeditionSummaryView> search(AuthenticatedUser actor, String query, String status) {
        return expeditions.search(actor.settlementId(), query, status).stream()
                .map(row -> new ApiModels.ExpeditionSummaryView(
                        row.id(), row.name(), row.target(), row.status(), row.plannedDeparture(),
                        row.startedAt(), row.finalizedAt(), loot(row)))
                .toList();
    }

    private ApiModels.DemoState warriorState(AuthenticatedUser actor, Instant at) {
        List<ApiModels.CrewView> ownCrew = crewViews(actor.settlementId()).stream()
                .filter(item -> item.userId().equals(actor.id()))
                .toList();
        Set<Long> ownExpeditionIds = ownCrew.stream().map(ApiModels.CrewView::expeditionId).collect(Collectors.toSet());
        List<ApiModels.ExpeditionView> ownExpeditions = expeditionViews(actor, at).stream()
                .filter(item -> ownExpeditionIds.contains(item.id()))
                .toList();
        return new ApiModels.DemoState(ownExpeditions, ownCrew, List.of(), List.of(), List.of(), List.of(), List.of(),
                actor.settlementName(), false);
    }

    private ApiModels.DemoState shipbuilderState(AuthenticatedUser actor, Instant at) {
        List<ApiModels.ShipView> work = ships(actor.settlementId(), at).stream()
                .filter(item -> item.stage() < 4 || "IN_CONSTRUCTION".equals(item.requestStatus()))
                .toList();
        Set<Long> expeditionIds = work.stream().map(ApiModels.ShipView::expeditionId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        List<ApiModels.ExpeditionView> related = expeditionViews(actor, at).stream()
                .filter(item -> expeditionIds.contains(item.id()))
                .toList();
        List<ApiModels.StockView> constructionStock = stock(actor.settlementId(), at).stream()
                .filter(item -> CONSTRUCTION_RESOURCES.contains(item.resource()))
                .toList();
        return new ApiModels.DemoState(related, List.of(), List.of(), work, shipTypes(), constructionStock, List.of(),
                actor.settlementName(), false);
    }

    private ApiModels.DemoState priestState(AuthenticatedUser actor, Instant at) {
        List<ApiModels.ShipView> awaitingBlessing = ships(actor.settlementId(), at).stream()
                .filter(item -> item.stage() == 3 && !item.blessed())
                .toList();
        Set<Long> expeditionIds = awaitingBlessing.stream().map(ApiModels.ShipView::expeditionId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        List<ApiModels.ExpeditionView> related = expeditionViews(actor, at).stream()
                .filter(item -> expeditionIds.contains(item.id()))
                .toList();
        return new ApiModels.DemoState(related, List.of(), List.of(), awaitingBlessing, List.of(), List.of(), List.of(),
                actor.settlementName(), false);
    }

    private List<ApiModels.ExpeditionView> expeditionViews(AuthenticatedUser actor, Instant at) {
        return expeditions.expeditions(actor.settlementId()).stream()
                .map(row -> expeditionView(actor, row, at))
                .toList();
    }

    private ApiModels.ExpeditionView expeditionView(AuthenticatedUser actor, ExpeditionDao.ExpeditionRow row, Instant at) {
        Long settlementId = actor.settlementId();
        List<ApiModels.FleetShipView> fleet = expeditions.fleet(settlementId, row.id(), at).stream()
                .map(ship -> new ApiModels.FleetShipView(ship.id(), ship.name(), ship.typeName(), ship.capacity(),
                        ship.stage(), ship.isReady(), ship.requestStatus()))
                .toList();
        int readyCapacity = fleet.stream().filter(ApiModels.FleetShipView::ready)
                .mapToInt(ApiModels.FleetShipView::capacity).sum();
        int plannedCapacity = fleet.stream().mapToInt(ApiModels.FleetShipView::capacity).sum();
        List<ApiModels.AuditView> history = audit.expeditionHistory(settlementId, row.id()).stream()
                .map(event -> new ApiModels.AuditView(event.id(), event.happenedAt(), event.actorRole(),
                        event.actorName(), event.eventType(), event.aggregateType(), event.aggregateId(),
                        event.details()))
                .toList();
        return new ApiModels.ExpeditionView(
                row.id(), row.name(), row.target(), row.status(), row.plannedDeparture(),
                row.crewSize(), readyCapacity, plannedCapacity, fleet, history,
                row.version(), row.immutable(), loot(row),
                preparationView(actor, settlementId, row.id(), at),
                row.startedAt(), row.finalizedAt());
    }

    private ApiModels.PreparationView preparationView(AuthenticatedUser actor, Long settlementId, Long expeditionId,
                                                      Instant at) {
        if (actor.role() != Role.JARL && actor.role() != Role.NAVIGATOR) {
            return null;
        }
        PreparationDetails details = expeditions.preparation(settlementId, expeditionId, at);
        List<ApiModels.RoutePoint> route = details.route().stream()
                .map(point -> new ApiModels.RoutePoint(point.name(), point.distanceKm()))
                .toList();
        if (actor.role() == Role.NAVIGATOR) {
            return new ApiModels.PreparationView(route, List.of(), List.of(), null, details.startedAt(), null);
        }
        return new ApiModels.PreparationView(
                route,
                recipe(details.needs()),
                details.reservations().stream()
                        .map(item -> new ApiModels.ReservationView(item.id(), item.status(), item.expiresAt(),
                                recipe(item.resources())))
                        .toList(),
                details.readiness(),
                details.startedAt(),
                snapshot(details.snapshot()));
    }

    private JsonNode snapshot(String value) {
        if (value == null) {
            return null;
        }
        try {
            return json.readTree(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Invalid departure snapshot", exception);
        }
    }

    private List<ApiModels.CrewView> crewViews(Long settlementId) {
        return expeditions.crew(settlementId).stream()
                .map(this::crewView)
                .toList();
    }

    private ApiModels.CrewView crewView(CrewDao.CrewRow row) {
        return new ApiModels.CrewView(row.id(), row.expeditionId(), row.userId(), row.userName(),
                row.expeditionRole(), row.participationStatus(), row.alive(), row.version());
    }

    private List<ApiModels.UserView> availableUsers(Long settlementId) {
        return expeditions.availableWarriors(settlementId).stream()
                .map(member -> new ApiModels.UserView(member.id(), member.displayName(), member.role().name()))
                .toList();
    }

    private List<ApiModels.ShipView> ships(Long settlementId, Instant at) {
        return fleetStock.ships(settlementId, at).stream()
                .map(this::shipView)
                .toList();
    }

    private ApiModels.ShipView shipView(ShipCard ship) {
        return new ApiModels.ShipView(
                ship.id(), ship.name(), ship.typeCode(), ship.typeName(), ship.capacity(), ship.stage(),
                STAGE_NAMES.get(ship.stage()), ship.stage() * 25, ship.blessed(), ship.version(), ship.available(),
                ship.expeditionId(), ship.expeditionName(), ship.requestStatus(),
                ship.requirements().stream()
                        .map(need -> new ApiModels.RequirementView(need.resource(), need.quantity(), need.available()))
                        .toList());
    }

    private List<ApiModels.ShipTypeView> shipTypes() {
        return fleetStock.shipTypes().stream()
                .map(this::shipTypeView)
                .toList();
    }

    private ApiModels.ShipTypeView shipTypeView(ShipTypeCard type) {
        return new ApiModels.ShipTypeView(type.code(), type.name(), type.capacity(), recipe(type.recipe()));
    }

    private List<ApiModels.StockView> stock(Long settlementId, Instant at) {
        return fleetStock.stock(settlementId, at).stream()
                .map(level -> new ApiModels.StockView(level.resource(), level.quantity(), level.version(),
                        level.reserved(), level.available()))
                .toList();
    }

    private List<ApiModels.AllocationView> allocations(Long settlementId) {
        return expeditions.allocations(settlementId).stream()
                .map(row -> new ApiModels.AllocationView(row.expeditionId(), row.recipient(), row.category(),
                        new ApiModels.LootRequest(row.gold(), row.provisions(), row.thralls())))
                .toList();
    }

    private List<ApiModels.RecipeResourceView> recipe(List<ResourceAmount> amounts) {
        return amounts.stream()
                .map(amount -> new ApiModels.RecipeResourceView(amount.resource(), amount.quantity()))
                .toList();
    }

    private ApiModels.LootRequest loot(ExpeditionDao.ExpeditionRow row) {
        return row.lootGold() == null
                ? null
                : new ApiModels.LootRequest(row.lootGold(), row.lootProvisions(), row.lootThralls());
    }
}
