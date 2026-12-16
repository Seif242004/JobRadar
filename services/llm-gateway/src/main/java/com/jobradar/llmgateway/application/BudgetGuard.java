package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.application.port.BudgetStore;
import com.jobradar.llmgateway.application.port.UsageLedger;
import com.jobradar.llmgateway.domain.BudgetLimits;
import com.jobradar.llmgateway.domain.BudgetPolicy;
import com.jobradar.llmgateway.domain.ModelSpec;
import com.jobradar.llmgateway.domain.Spend;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Applies {@link BudgetPolicy} with today's spend. Days start at midnight Africa/Cairo, where the product's
 * users live. Spend is read from the ledger and cached for a few seconds, and the cache is bumped locally on
 * every recorded call, so a burst of requests cannot slip past a cap between two reads.
 */
public class BudgetGuard {

    public static final ZoneId BUDGET_ZONE = ZoneId.of("Africa/Cairo");
    private static final String GLOBAL_KEY = "global";

    private final UsageLedger ledger;
    private final BudgetStore store;
    private final BudgetLimits defaults;
    private final Clock clock;
    private final Duration cacheTtl;
    private final Map<String, Cached<Spend>> spendCache = new ConcurrentHashMap<>();
    private final Map<String, Cached<BudgetLimits>> limitsCache = new ConcurrentHashMap<>();

    private record Cached<T>(T value, Instant readAt, LocalDate day) {}

    public BudgetGuard(UsageLedger ledger, BudgetStore store, BudgetLimits defaults, Clock clock, Duration cacheTtl) {
        this.ledger = ledger;
        this.store = store;
        this.defaults = defaults;
        this.clock = clock;
        this.cacheTtl = cacheTtl;
    }

    public boolean allows(ModelSpec model, BigDecimal estimatedCost, UUID userId) {
        return BudgetPolicy.allows(model, estimatedCost, limits(userId), spend(userId));
    }

    public boolean exhausted(UUID userId) {
        return BudgetPolicy.exhausted(limits(userId), spend(userId));
    }

    /** Called after every ledger write so cached spend stays current between reads. */
    public void recorded(UUID userId, BigDecimal costUsd, boolean countsAsCall) {
        LocalDate today = today();
        String key = key(userId);
        spendCache.computeIfPresent(key, (k, c) -> c.day().equals(today)
                ? new Cached<>(c.value().plus(costUsd, countsAsCall), c.readAt(), c.day()) : null);
        if (userId != null) {
            // Other users' cached figures also include global spend; let them re-read soon rather than drift.
            spendCache.entrySet().removeIf(e -> !e.getKey().equals(key));
        }
    }

    public Spend spend(UUID userId) {
        LocalDate today = today();
        Instant now = clock.instant();
        String key = key(userId);
        Cached<Spend> cached = spendCache.get(key);
        if (cached != null && cached.day().equals(today) && cached.readAt().plus(cacheTtl).isAfter(now)) {
            return cached.value();
        }
        Spend fresh = ledger.spendSince(startOfDay(today), userId);
        spendCache.put(key, new Cached<>(fresh, now, today));
        return fresh;
    }

    public BudgetLimits limits(UUID userId) {
        Instant now = clock.instant();
        String key = key(userId);
        Cached<BudgetLimits> cached = limitsCache.get(key);
        if (cached != null && cached.readAt().plus(cacheTtl.multipliedBy(6)).isAfter(now)) {
            return cached.value();
        }
        BigDecimal globalUsd = store.find(BudgetStore.Scope.GLOBAL, GLOBAL_KEY)
                .map(BudgetStore.Limit::dailyUsd).orElse(defaults.globalDailyUsd());
        Optional<BudgetStore.Limit> user = userId == null ? Optional.empty()
                : store.find(BudgetStore.Scope.USER, userId.toString());
        BudgetLimits limits = new BudgetLimits(globalUsd,
                user.map(BudgetStore.Limit::dailyUsd).orElse(defaults.userDailyUsd()),
                user.map(BudgetStore.Limit::dailyCalls).orElse(defaults.userDailyCalls()));
        // Calls without a user (background jobs) are bounded by the global cap only.
        if (userId == null) {
            limits = new BudgetLimits(limits.globalDailyUsd(), null, null);
        }
        limitsCache.put(key, new Cached<>(limits, now, today()));
        return limits;
    }

    public LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), BUDGET_ZONE);
    }

    public static Instant startOfDay(LocalDate day) {
        return day.atStartOfDay(BUDGET_ZONE).toInstant();
    }

    private static String key(UUID userId) {
        return userId == null ? GLOBAL_KEY : userId.toString();
    }
}
