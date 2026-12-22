package com.drakkar.erp.audit;

public record StateChanged(Long settlementId, String aggregateType, Long aggregateId) {}
