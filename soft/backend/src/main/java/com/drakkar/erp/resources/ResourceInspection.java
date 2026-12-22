package com.drakkar.erp.resources;

import java.time.Instant;
import java.util.List;

public record ResourceInspection(
        Long settlementId,
        Long expeditionId,
        List<Long> shipIds,
        List<ResourceAmount> needs,
        Instant at
) {
}
