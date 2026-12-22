package com.drakkar.erp.expedition;

import com.drakkar.erp.access.AccessApi;
import com.drakkar.erp.access.AuthenticatedUser;
import com.drakkar.erp.audit.AuditLog;
import com.drakkar.erp.dto.ApiModels;
import com.drakkar.erp.infrastructure.DatabaseClock;
import com.drakkar.erp.infrastructure.TransactionSupport;
import com.drakkar.erp.resources.ConsumeSupplies;
import com.drakkar.erp.resources.FleetStockApi;
import com.drakkar.erp.resources.FleetStockStatus;
import com.drakkar.erp.resources.ResourceAmount;
import com.drakkar.erp.resources.ResourceInspection;
import com.drakkar.erp.resources.ShipFacts;
import com.drakkar.erp.shared.DomainException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ExpeditionService implements ExpeditionCommands {
    private final ExpeditionDao dao;
    private final CrewDao crew;
    private final FleetStockApi stock;
    private final ReadinessService readiness;
    private final AccessApi access;
    private final AuditLog audit;
    private final TransactionSupport transactions;
    private final DatabaseClock clock;
    private final ObjectMapper json;
    private final WergildCalculator calculator = new WergildCalculator();

    public ExpeditionService(ExpeditionDao dao, CrewDao crew, FleetStockApi stock, ReadinessService readiness,
                             AccessApi access, AuditLog audit, TransactionSupport transactions,
                             DatabaseClock clock, ObjectMapper json) {
        this.dao = dao;
        this.crew = crew;
        this.stock = stock;
        this.readiness = readiness;
        this.access = access;
        this.audit = audit;
        this.transactions = transactions;
        this.clock = clock;
        this.json = json;
    }

    @Override
    @Transactional
    public Long create(AuthenticatedUser actor, ApiModels.CreateExpeditionRequest request) {
        transactions.lockSettlement(actor.settlementId());
        String name = request.name().trim();
        String target = request.target().trim();
        Long id = dao.create(actor.settlementId(), name, target, request.plannedDeparture());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("name", name);
        details.put("target", target);
        details.put("plannedDeparture", request.plannedDeparture().toString());
        details.put("to", "PREPARATION");
        details.put("result", "APPLIED");
        audit.append(actor, "EXPEDITION_PLANNED", "EXPEDITION", id, details);
        return id;
    }

    @Override
    @Transactional
    public void start(AuthenticatedUser actor, Long expeditionId, ApiModels.StartExpeditionRequest request) {
        transactions.lockSettlement(actor.settlementId());
        ExpeditionState state = findExpedition(actor.settlementId(), expeditionId, true);
        if (!state.isInPreparation()) {
            throw DomainException.conflict(
                    "EXPEDITION_NOT_IN_PREPARATION",
                    "Начать можно только поход на этапе подготовки");
        }
        if (state.version() != request.expectedVersion()) {
            throw DomainException.conflict("STALE_EXPEDITION", "Данные похода устарели");
        }

        stock.lockStock(actor.settlementId());
        Instant at = clock.now();
        PreparationData plan = dao.preparation(expeditionId, state, crew.crewCounts(expeditionId));
        FleetStockStatus facts = stock.inspect(new ResourceInspection(
                actor.settlementId(), expeditionId, plan.shipIds(), plan.needs(), at));
        ApiModels.ReadinessView report = readiness.check(plan, facts);
        if (!report.ready()) {
            ApiModels.Blocker blocker = report.blockers().get(0);
            throw DomainException.conflict(blocker.code(), blocker.message());
        }

        stock.consume(new ConsumeSupplies(actor.settlementId(), expeditionId, plan.needs(), at));
        dao.saveDeparture(expeditionId, at, toJson(snapshot(actor.settlementId(), expeditionId, plan, facts)));
        if (!dao.markSailing(actor.settlementId(), expeditionId, request.expectedVersion())) {
            throw DomainException.conflict("STALE_EXPEDITION", "Данные похода устарели");
        }
        audit.append(actor, "EXPEDITION_STARTED", "EXPEDITION", expeditionId, Map.of(
                "from", "PREPARATION",
                "to", "SAILING",
                "version", request.expectedVersion() + 1,
                "result", "APPLIED"));
    }

    @Override
    public List<ApiModels.AllocationView> preview(AuthenticatedUser actor, Long expeditionId,
                                                  ApiModels.FinalizeRequest request) {
        ExpeditionState state = findExpedition(actor.settlementId(), expeditionId, false);
        validateCanFinalize(state, request.expectedVersion());
        return toViews(expeditionId, calculate(expeditionId, request));
    }

    @Override
    @Transactional
    public List<ApiModels.AllocationView> finalizeExpedition(AuthenticatedUser actor, Long expeditionId,
                                                             ApiModels.FinalizeRequest request) {
        transactions.lockSettlement(actor.settlementId());
        ExpeditionState state = findExpedition(actor.settlementId(), expeditionId, true);
        validateCanFinalize(state, request.expectedVersion());
        List<WergildCalculator.Allocation> allocations = calculate(expeditionId, request);

        Set<Long> fallen = new HashSet<>(request.fallenAssignmentIds());
        for (Long assignmentId : fallen) {
            if (!crew.markFallen(expeditionId, assignmentId)) {
                throw DomainException.conflict(
                        "INVALID_FALLEN_LIST",
                        "Список потерь содержит участника из другого похода");
            }
        }
        for (WergildCalculator.Allocation allocation : allocations) {
            dao.addAllocation(expeditionId, allocation.recipient(), allocation.category(),
                    allocation.loot().gold(), allocation.loot().provisions(), allocation.loot().thralls());
        }

        ApiModels.LootRequest loot = request.loot();
        stock.receive(actor.settlementId(), List.of(
                new ResourceAmount("GOLD", loot.gold()),
                new ResourceAmount("PROVISIONS", loot.provisions()),
                new ResourceAmount("THRALLS", loot.thralls())));
        if (!dao.complete(actor.settlementId(), expeditionId, request.expectedVersion(),
                loot.gold(), loot.provisions(), loot.thralls())) {
            throw DomainException.conflict("STALE_EXPEDITION", "Итоги похода уже были изменены");
        }

        audit.append(actor, "LOOT_RECEIVED", "STOCK", actor.settlementId(), Map.of(
                "expeditionId", expeditionId,
                "gold", loot.gold(),
                "provisions", loot.provisions(),
                "thralls", loot.thralls(),
                "result", "APPLIED"));
        audit.append(actor, "EXPEDITION_FINALIZED", "EXPEDITION", expeditionId, Map.of(
                "from", "SAILING",
                "to", "COMPLETED",
                "allocations", allocations.size(),
                "fallen", fallen.size(),
                "result", "APPLIED"));
        return toViews(expeditionId, allocations);
    }

    private DepartureSnapshot snapshot(Long settlementId, Long expeditionId, PreparationData plan,
                                       FleetStockStatus facts) {
        List<CrewDao.Assignment> confirmed = crew.confirmed(expeditionId);
        Map<Long, String> names = access.displayNames(settlementId,
                confirmed.stream().map(CrewDao.Assignment::userId).toList());
        List<DepartureSnapshot.CrewEntry> crewEntries = confirmed.stream()
                .map(member -> new DepartureSnapshot.CrewEntry(member.id(), member.userId(),
                        names.get(member.userId()), member.expeditionRole()))
                .toList();
        List<DepartureSnapshot.FleetEntry> fleet = facts.ships().stream()
                .sorted(Comparator.comparing(ShipFacts::id))
                .map(ship -> new DepartureSnapshot.FleetEntry(ship.id(), ship.name(), ship.typeName(), ship.capacity()))
                .toList();
        return new DepartureSnapshot(crewEntries, fleet, plan.route(), plan.needs());
    }

    private String toJson(DepartureSnapshot snapshot) {
        try {
            return json.writeValueAsString(snapshot);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Снимок подготовки не сериализуется", exception);
        }
    }

    private ExpeditionState findExpedition(Long settlementId, Long expeditionId, boolean lock) {
        ExpeditionState state = dao.findState(settlementId, expeditionId, lock);
        if (state == null) {
            throw DomainException.notFound("Поход");
        }
        return state;
    }

    private void validateCanFinalize(ExpeditionState state, int expectedVersion) {
        if (state.immutable()) {
            throw DomainException.conflict("RESULTS_IMMUTABLE", "Итоги уже утверждены и доступны только для чтения");
        }
        if (!state.isSailing()) {
            throw DomainException.conflict("EXPEDITION_NOT_SAILING", "Завершить можно только поход со статусом «В плавании»");
        }
        if (state.version() != expectedVersion) {
            throw DomainException.conflict("STALE_EXPEDITION", "Данные похода устарели");
        }
    }

    private List<WergildCalculator.Allocation> calculate(Long expeditionId, ApiModels.FinalizeRequest request) {
        List<CrewMember> members = crew.confirmedCrew(expeditionId);
        Set<Long> crewIds = members.stream().map(CrewMember::assignmentId).collect(Collectors.toSet());
        if (!crewIds.containsAll(request.fallenAssignmentIds())) {
            throw DomainException.conflict(
                    "INVALID_FALLEN_LIST",
                    "Потери можно отмечать только среди подтверждённых участников");
        }
        Set<Long> fallen = new HashSet<>(request.fallenAssignmentIds());
        List<WergildCalculator.Claimant> claimants = members.stream()
                .map(member -> new WergildCalculator.Claimant(member.name(), !fallen.contains(member.assignmentId())))
                .toList();
        Loot loot = new Loot(request.loot().gold(), request.loot().provisions(), request.loot().thralls());
        return calculator.calculate(loot, claimants);
    }

    private List<ApiModels.AllocationView> toViews(Long expeditionId, List<WergildCalculator.Allocation> allocations) {
        return allocations.stream()
                .map(allocation -> new ApiModels.AllocationView(
                        expeditionId,
                        allocation.recipient(),
                        allocation.category(),
                        new ApiModels.LootRequest(
                                allocation.loot().gold(),
                                allocation.loot().provisions(),
                                allocation.loot().thralls())))
                .toList();
    }
}
