package com.drakkar.erp.expedition;

import com.drakkar.erp.access.Member;
import com.drakkar.erp.resources.ShipFacts;

import java.time.Instant;
import java.util.List;

public interface ExpeditionQueries {
    List<ExpeditionDao.ExpeditionRow> expeditions(Long settlementId);

    List<ExpeditionDao.ExpeditionRow> search(Long settlementId, String query, String status);

    List<CrewDao.CrewRow> crew(Long settlementId);

    List<Member> availableWarriors(Long settlementId);

    List<ExpeditionDao.AllocationRow> allocations(Long settlementId);

    List<ShipFacts> fleet(Long settlementId, Long expeditionId, Instant at);

    PreparationDetails preparation(Long settlementId, Long expeditionId, Instant at);
}
