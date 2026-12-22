package com.drakkar.erp.resources;

import java.time.Instant;
import java.util.List;

public record ConsumeSupplies(Long settlementId, Long expeditionId, List<ResourceAmount> needs, Instant at) {
}
