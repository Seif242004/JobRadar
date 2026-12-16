package com.jobradar.agent.domain;

import java.math.BigDecimal;

/**
 * Running totals of one agent run, accumulated from the gateway's {@code usage} on every model call.
 *
 * @param steps    model calls plus tool calls
 * @param provider the provider that answered the last model call
 * @param model    the model that answered the last model call
 */
public record RunTotals(int steps, int llmCalls, int inputTokens, int outputTokens, BigDecimal costUsd,
        String provider, String model) {

    public static final RunTotals ZERO = new RunTotals(0, 0, 0, 0, BigDecimal.ZERO, null, null);

    public RunTotals {
        costUsd = costUsd == null ? BigDecimal.ZERO : costUsd;
    }

    public RunTotals plusLlm(int input, int output, BigDecimal cost, String byProvider, String byModel) {
        return new RunTotals(steps + 1, llmCalls + 1, inputTokens + input, outputTokens + output,
                costUsd.add(cost == null ? BigDecimal.ZERO : cost),
                byProvider == null ? provider : byProvider, byModel == null ? model : byModel);
    }

    public RunTotals plusTools(int calls) {
        return new RunTotals(steps + calls, llmCalls, inputTokens, outputTokens, costUsd, provider, model);
    }

    public int tokens() {
        return inputTokens + outputTokens;
    }
}
