package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.application.port.BudgetStore;
import com.jobradar.llmgateway.application.port.UsageLedger;
import com.jobradar.starter.events.IdempotentConsumer;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;

/** Erases a deleted user's ledger rows and budget override ({@code user.deleted}), once per event. */
public class UserErasureService {

    private static final Logger log = LoggerFactory.getLogger(UserErasureService.class);

    private final UsageLedger ledger;
    private final BudgetStore budgets;
    private final IdempotentConsumer idempotency;

    public UserErasureService(UsageLedger ledger, BudgetStore budgets, IdempotentConsumer idempotency) {
        this.ledger = ledger;
        this.budgets = budgets;
        this.idempotency = idempotency;
    }

    @Transactional
    public void erase(UUID eventId, UUID userId) {
        if (!idempotency.firstDelivery(eventId)) {
            return;
        }
        int rows = ledger.deleteUser(userId);
        budgets.deleteUser(userId.toString());
        log.info("Erased LLM usage for a deleted user: rows={}", rows);
    }
}
