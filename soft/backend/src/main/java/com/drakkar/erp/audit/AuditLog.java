package com.drakkar.erp.audit;

import com.drakkar.erp.access.AuthenticatedUser;

import java.util.List;
import java.util.Map;

public interface AuditLog {
    void append(AuthenticatedUser actor, String eventType, String aggregateType, Long aggregateId,
                Map<String, ?> details);

    void appendSystem(Long settlementId, String eventType, String aggregateType, Long aggregateId,
                      Map<String, ?> details);

    List<AuditEntry> expeditionHistory(Long settlementId, Long expeditionId);
}
