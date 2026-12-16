package com.jobradar.llmgateway.application.port;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One row of the usage ledger: one provider attempt, or one cache hit. */
public record UsageRecord(UUID id, UUID userId, String purpose, String provider, String model, String profile,
        int inputTokens, int outputTokens, BigDecimal costUsd, long latencyMs, String outcome, boolean cached,
        Instant createdAt) {}
