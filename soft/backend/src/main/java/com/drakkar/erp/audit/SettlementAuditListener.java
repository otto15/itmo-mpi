package com.drakkar.erp.audit;

import com.drakkar.erp.access.SettlementProvisioned;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class SettlementAuditListener {
    private final AuditLog audit;

    public SettlementAuditListener(AuditLog audit) {
        this.audit = audit;
    }

    @EventListener
    public void provisioned(SettlementProvisioned event) {
        audit.appendSystem(event.settlementId(), "SETTLEMENT_CREATED", "SETTLEMENT", event.settlementId(),
                Map.of("name", event.settlementName()));
    }
}
