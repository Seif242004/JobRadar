package com.jobradar.llmgateway.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.llmgateway.application.Fakes.InMemoryBudgets;
import com.jobradar.llmgateway.application.Fakes.InMemoryLedger;
import com.jobradar.llmgateway.application.port.BudgetStore;
import com.jobradar.llmgateway.application.port.UsageRecord;
import com.jobradar.llmgateway.domain.BudgetLimits;
import com.jobradar.llmgateway.domain.ModelSpec;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BudgetGuardTest {

    private final InMemoryLedger ledger = new InMemoryLedger();
    private final InMemoryBudgets budgets = new InMemoryBudgets();
    private final UUID user = UUID.randomUUID();
    private final ModelSpec paid = Fakes.model("p", "m", 1, 1);
    private final ModelSpec free = Fakes.model("f", "m", 0, 0);

    private BudgetGuard guard(Instant now, BudgetLimits limits) {
        return new BudgetGuard(ledger, budgets, limits, Clock.fixed(now, ZoneOffset.UTC), Duration.ZERO);
    }

    private void spent(Instant at, UUID who, String usd) {
        ledger.record(new UsageRecord(UUID.randomUUID(), who, "t", "p", "m", "fast", 0, 0, new BigDecimal(usd), 1,
                "ok", false, at));
    }

    @Test
    void theBudgetDayStartsAtMidnightInCairo() {
        // 2026-12-15T22:30Z is 00:30 on Dec 16 in Cairo (UTC+2): yesterday's spend does not count.
        BudgetGuard guard = guard(Instant.parse("2026-12-15T22:30:00Z"), new BudgetLimits(null, new BigDecimal("1"), null));
        spent(Instant.parse("2026-12-15T21:59:00Z"), user, "5");
        spent(Instant.parse("2026-12-15T22:10:00Z"), user, "0.40");

        assertThat(guard.today()).isEqualTo(LocalDate.of(2026, 12, 16));
        assertThat(guard.spend(user).userUsd()).isEqualByComparingTo("0.40");
        assertThat(guard.allows(paid, new BigDecimal("0.5"), user)).isTrue();
        assertThat(guard.allows(paid, new BigDecimal("0.7"), user)).isFalse();
    }

    @Test
    void freeModelsAreAlwaysAllowed() {
        BudgetGuard guard = guard(Instant.parse("2026-12-16T10:00:00Z"), new BudgetLimits(new BigDecimal("1"), null, null));
        spent(Instant.parse("2026-12-16T09:00:00Z"), null, "2");

        assertThat(guard.exhausted(user)).isTrue();
        assertThat(guard.allows(paid, BigDecimal.ZERO, user)).isFalse();
        assertThat(guard.allows(free, BigDecimal.ZERO, user)).isTrue();
    }

    @Test
    void databaseOverridesReplaceDefaults() {
        BudgetGuard guard = guard(Instant.parse("2026-12-16T10:00:00Z"), new BudgetLimits(null, new BigDecimal("1"), 100));
        budgets.limits.put("USER:" + user, new BudgetStore.Limit(new BigDecimal("0.10"), 2));

        assertThat(guard.limits(user).userDailyUsd()).isEqualByComparingTo("0.10");
        assertThat(guard.limits(user).userDailyCalls()).isEqualTo(2);
        assertThat(guard.limits(UUID.randomUUID()).userDailyUsd()).isEqualByComparingTo("1");
    }

    @Test
    void recordedSpendIsVisibleThroughTheCache() {
        BudgetGuard cached = new BudgetGuard(ledger, budgets, new BudgetLimits(null, new BigDecimal("1"), null),
                Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), ZoneOffset.UTC), Duration.ofMinutes(5));

        assertThat(cached.spend(user).userUsd()).isZero();
        cached.recorded(user, new BigDecimal("0.30"), true);

        assertThat(cached.spend(user).userUsd()).isEqualByComparingTo("0.30");
        assertThat(cached.spend(user).userCalls()).isEqualTo(1);
    }

    @Test
    void startOfDayIsMidnightCairoTime() {
        assertThat(BudgetGuard.startOfDay(LocalDate.of(2026, 12, 16))).isEqualTo(Instant.parse("2026-12-15T22:00:00Z"));
    }
}
