package com.jobradar.llmgateway.application.port;

import com.jobradar.llmgateway.domain.ChatChunk;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ChatResponse;
import java.util.stream.Stream;

/**
 * A wire protocol adapter for chat completions. One instance serves one configured provider (an
 * OpenAI-compatible adapter instance for Groq, another for Mistral, and so on).
 *
 * <p>Failures are reported as {@link ProviderException} so the router can tell a rate limit from a bad
 * request. Calls block; the gateway runs on virtual threads, so blocking is cheap.
 */
public interface ChatProvider {

    /** The configured provider id, for example {@code groq}. */
    String id();

    /** What the wire protocol supports; each model's own capabilities narrow this further. */
    ProviderCapabilities capabilities();

    ChatResponse chat(ChatRequest request);

    /**
     * Streams the answer. The HTTP request is sent before this method returns, so connection errors and
     * error statuses surface here (and the router can still fall back); the returned stream is lazy and
     * must be closed, which releases the connection.
     */
    Stream<ChatChunk> stream(ChatRequest request);
}
