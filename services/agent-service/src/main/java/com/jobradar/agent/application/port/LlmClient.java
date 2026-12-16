package com.jobradar.agent.application.port;

/**
 * llm-gateway, the only way this service reaches a model. The gateway owns providers, fallback,
 * budgets and caching; this port only carries the conversation there and the answer back.
 */
public interface LlmClient {

    /**
     * Streams one completion: text tokens go to {@code tokens} as they arrive; the full message (with any
     * tool calls) and the usage come back when the stream ends.
     *
     * @throws LlmException       when the gateway refuses or fails (budget spent, no provider, bad request)
     * @throws RunCancelledException when {@code cancellation} fired while streaming
     */
    LlmResponse stream(LlmRequest request, TokenSink tokens, Cancellation cancellation);

    /** A blocking completion, used by the task prompts behind some tools. */
    LlmResponse complete(LlmRequest request);

    @FunctionalInterface
    interface TokenSink {
        void token(String text);
    }
}
