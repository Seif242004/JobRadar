package com.jobradar.llmgateway.domain;

/**
 * One piece of a streamed answer. Adapters reassemble tool-call fragments themselves, so a caller only
 * ever sees whole tool calls, and every stream ends with exactly one {@link Finished}.
 */
public sealed interface ChatChunk {

    /** A piece of generated text. */
    record Token(String text) implements ChatChunk {}

    /** A complete tool call (its argument fragments already joined). */
    record ToolCallReady(ToolCall call) implements ChatChunk {}

    /** The end of the stream, with the finish reason and usage when the provider reports them. */
    record Finished(FinishReason reason, Usage usage) implements ChatChunk {}
}
