package com.drakkar.erp.audit;

import java.time.Instant;

public record AuditEntry(
        long id,
        Instant happenedAt,
        String actorRole,
        String actorName,
        String eventType,
        String aggregateType,
        Long aggregateId,
        String details
) {
}
