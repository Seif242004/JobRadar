package com.jobradar.llmgateway.domain;

import java.math.BigDecimal;

/**
 * Tokens consumed by one call and what they cost. Adapters report tokens only; the gateway adds the cost
 * from the model catalog.
 */
public record Usage(int inputTokens, int outputTokens, BigDecimal costUsd) {

    public static final Usage ZERO = new Usage(0, 0, BigDecimal.ZERO);

    public Usage {
        inputTokens = Math.max(0, inputTokens);
        outputTokens = Math.max(0, outputTokens);
        costUsd = costUsd == null ? BigDecimal.ZERO : costUsd;
    }

    public static Usage tokens(int inputTokens, int outputTokens) {
        return new Usage(inputTokens, outputTokens, BigDecimal.ZERO);
    }

    public Usage withCost(BigDecimal cost) {
        return new Usage(inputTokens, outputTokens, cost);
    }
}
