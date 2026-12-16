package com.jobradar.llmgateway.application.port;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Budget overrides kept in the database, so an operator can raise one user's cap without a redeploy.
 * Configuration supplies the defaults.
 */
public interface BudgetStore {

    enum Scope { GLOBAL, USER }

    /** A stored override; a null field keeps the configured default for that cap. */
    record Limit(BigDecimal dailyUsd, Integer dailyCalls) {}

    Optional<Limit> find(Scope scope, String subject);

    int deleteUser(String userId);
}
