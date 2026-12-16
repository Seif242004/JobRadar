package com.jobradar.llmgateway.application.port;

import com.jobradar.llmgateway.domain.Spend;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** Persistent record of every attempt; the source of truth for budgets and the usage view. */
public interface UsageLedger {

    void record(UsageRecord record);

    /** Spend since {@code start}, globally and for {@code userId} (user figures are zero when it is null). */
    Spend spendSince(Instant start, UUID userId);

    List<UsageSummaryRow> summary(UUID userId, Instant since, ZoneId zone);

    int deleteUser(UUID userId);
}
