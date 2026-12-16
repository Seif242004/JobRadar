package com.jobradar.llmgateway.domain;

import java.math.BigDecimal;

/**
 * Decides whether a candidate model may be called given today's spend. Free models are always allowed:
 * once a budget is spent the gateway degrades to free candidates (NVIDIA's free endpoints, local Ollama)
 * rather than stopping. A paid candidate is refused when a cap is already reached, or when this call's
 * estimated worst-case cost would push spend over a USD cap.
 */
public final class BudgetPolicy {

    private BudgetPolicy() {}

    public static boolean exhausted(BudgetLimits limits, Spend spend) {
        return reached(limits.globalDailyUsd(), spend.globalUsd())
                || reached(limits.userDailyUsd(), spend.userUsd())
                || (limits.userDailyCalls() != null && spend.userCalls() >= limits.userDailyCalls());
    }

    public static boolean allows(ModelSpec model, BigDecimal estimatedCost, BudgetLimits limits, Spend spend) {
        if (model.isFree()) {
            return true;
        }
        if (exhausted(limits, spend)) {
            return false;
        }
        return fits(limits.globalDailyUsd(), spend.globalUsd(), estimatedCost)
                && fits(limits.userDailyUsd(), spend.userUsd(), estimatedCost);
    }

    private static boolean reached(BigDecimal cap, BigDecimal spent) {
        return cap != null && spent.compareTo(cap) >= 0;
    }

    private static boolean fits(BigDecimal cap, BigDecimal spent, BigDecimal estimate) {
        return cap == null || spent.add(estimate).compareTo(cap) <= 0;
    }
}
