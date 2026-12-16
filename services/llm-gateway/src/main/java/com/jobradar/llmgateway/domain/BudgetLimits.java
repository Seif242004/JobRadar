package com.jobradar.llmgateway.domain;

import java.math.BigDecimal;

/**
 * Daily caps. A null field means "no cap".
 *
 * @param globalDailyUsd  spend across all callers per day
 * @param userDailyUsd    spend per user per day
 * @param userDailyCalls  successful, uncached calls per user per day
 */
public record BudgetLimits(BigDecimal globalDailyUsd, BigDecimal userDailyUsd, Integer userDailyCalls) {

    public static final BudgetLimits UNLIMITED = new BudgetLimits(null, null, null);
}
