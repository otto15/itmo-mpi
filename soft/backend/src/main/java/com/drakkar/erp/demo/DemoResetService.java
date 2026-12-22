package com.drakkar.erp.demo;

import com.drakkar.erp.audit.StateChanged;
import com.drakkar.erp.infrastructure.TransactionSupport;
import com.drakkar.erp.shared.DomainException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DemoResetService {
    public static final Long DEFAULT_SETTLEMENT_ID = 1L;

    private final DemoResetDao dao;
    private final TransactionSupport transactions;
    private final ApplicationEventPublisher events;

    public DemoResetService(DemoResetDao dao, TransactionSupport transactions, ApplicationEventPublisher events) {
        this.dao = dao;
        this.transactions = transactions;
        this.events = events;
    }

    @Transactional
    public void reset() {
        reset(DEFAULT_SETTLEMENT_ID);
    }

    @Transactional
    public void reset(Long settlementId) {
        if (!DEFAULT_SETTLEMENT_ID.equals(settlementId)) {
            throw DomainException.conflict(
                    "DEMO_RESET_NOT_AVAILABLE",
                    "Исходный набор данных доступен только для демонстрационного поселения");
        }
        transactions.lockSettlement(settlementId);
        dao.reset(settlementId);
        dao.seedPreparation(settlementId);
        events.publishEvent(new StateChanged(settlementId, "SETTLEMENT", settlementId));
    }
}
