package com.drakkar.erp.expedition;

import com.drakkar.erp.access.AccessApi;
import com.drakkar.erp.access.Member;
import com.drakkar.erp.access.Role;
import com.drakkar.erp.resources.FleetStockApi;
import com.drakkar.erp.resources.FleetStockStatus;
import com.drakkar.erp.resources.ResourceInspection;
import com.drakkar.erp.resources.ShipFacts;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class ExpeditionQueryService implements ExpeditionQueries {
    private final ExpeditionDao dao;
    private final CrewDao crew;
    private final FleetStockApi stock;
    private final ReadinessService readiness;
    private final AccessApi access;

    public ExpeditionQueryService(ExpeditionDao dao, CrewDao crew, FleetStockApi stock, ReadinessService readiness,
                                  AccessApi access) {
        this.dao = dao;
        this.crew = crew;
        this.stock = stock;
        this.readiness = readiness;
        this.access = access;
    }

    @Override
    public List<ExpeditionDao.ExpeditionRow> expeditions(Long settlementId) {
        return dao.expeditions(settlementId);
    }

    @Override
    public List<ExpeditionDao.ExpeditionRow> search(Long settlementId, String query, String status) {
        String text = query == null ? "" : query.trim();
        String normalizedStatus = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        return dao.search(settlementId, text, normalizedStatus);
    }

    @Override
    public List<CrewDao.CrewRow> crew(Long settlementId) {
        return crew.crew(settlementId);
    }

    @Override
    public List<Member> availableWarriors(Long settlementId) {
        Set<Long> occupied = crew.occupiedUserIds(settlementId);
        return access.members(settlementId, Role.WARRIOR).stream()
                .filter(member -> !occupied.contains(member.id()))
                .toList();
    }

    @Override
    public List<ExpeditionDao.AllocationRow> allocations(Long settlementId) {
        return dao.allocations(settlementId);
    }

    @Override
    public List<ShipFacts> fleet(Long settlementId, Long expeditionId, Instant at) {
        return stock.inspect(new ResourceInspection(settlementId, expeditionId, dao.shipIds(expeditionId), List.of(), at))
                .ships();
    }

    @Override
    public PreparationDetails preparation(Long settlementId, Long expeditionId, Instant at) {
        ExpeditionState state = dao.findState(settlementId, expeditionId, false);
        PreparationData plan = dao.preparation(expeditionId, state, crew.crewCounts(expeditionId));
        FleetStockStatus facts = stock.inspect(new ResourceInspection(
                settlementId, expeditionId, plan.shipIds(), plan.needs(), at));
        ExpeditionDao.Departure departure = dao.departure(expeditionId);
        return new PreparationDetails(
                plan.route(),
                plan.needs(),
                stock.expeditionReservations(expeditionId, at),
                readiness.check(plan, facts),
                departure == null ? null : departure.startedAt(),
                departure == null ? null : departure.snapshot());
    }
}
