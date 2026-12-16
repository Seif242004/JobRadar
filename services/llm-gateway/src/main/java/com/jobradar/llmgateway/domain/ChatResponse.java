package com.jobradar.llmgateway.domain;

import java.util.Objects;

/**
 * What a provider answered, already translated to the neutral model.
 *
 * @param providerResponseId the provider's own id for the completion, when it sends one
 * @param model              the model that actually answered (providers may resolve aliases)
 * @param message            the assistant message, possibly with tool calls
 * @param finishReason       why generation stopped
 * @param usage              token counts (cost is added by the gateway)
 */
public record ChatResponse(String providerResponseId, String model, ChatMessage message, FinishReason finishReason,
        Usage usage) {

    public ChatResponse {
        Objects.requireNonNull(message, "message");
        finishReason = finishReason == null ? FinishReason.STOP : finishReason;
        usage = usage == null ? Usage.ZERO : usage;
    }
}
