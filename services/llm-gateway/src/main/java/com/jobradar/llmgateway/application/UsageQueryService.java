package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.application.port.UsageLedger;
import com.jobradar.llmgateway.application.port.UsageSummaryRow;
import com.jobradar.llmgateway.domain.BudgetLimits;
import com.jobradar.llmgateway.domain.Spend;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A user's own LLM usage, for the settings page ({@code GET /api/llm/usage} through the gateway). */
public class UsageQueryService {

    public static final int MAX_DAYS = 90;

    /** Usage by day/provider/purpose, today's spend and the caps that apply to this user. */
    public record UsageReport(LocalDate from, LocalDate to, List<UsageSummaryRow> rows, BigDecimal totalCostUsd,
            long totalCalls, Spend today, BudgetLimits limits) {}

    private final UsageLedger ledger;
    private final BudgetGuard budget;

    public UsageQueryService(UsageLedger ledger, BudgetGuard budget) {
        this.ledger = ledger;
        this.budget = budget;
    }

    public UsageReport report(UUID userId, int days) {
        int span = Math.max(1, Math.min(MAX_DAYS, days));
        LocalDate today = budget.today();
        LocalDate from = today.minusDays(span - 1L);
        List<UsageSummaryRow> rows = ledger.summary(userId, BudgetGuard.startOfDay(from), BudgetGuard.BUDGET_ZONE);
        BigDecimal total = rows.stream().map(UsageSummaryRow::costUsd).reduce(BigDecimal.ZERO, BigDecimal::add);
        long calls = rows.stream().mapToLong(UsageSummaryRow::calls).sum();
        return new UsageReport(from, today, rows, total, calls, budget.spend(userId), budget.limits(userId));
    }
}
