package com.jobradar.llmgateway.application.port;

import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.Usage;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Cache for deterministic chat answers and per-text embeddings. Implementations must never throw: a cache
 * outage degrades to a miss, never to a failed request.
 */
public interface ResponseCache {

    record CachedChat(String provider, String model, ChatMessage message, FinishReason finishReason, Usage usage) {}

    Optional<CachedChat> getChat(String key);

    void putChat(String key, CachedChat value, Duration ttl);

    /** Looks up many vectors at once; missing keys are absent from the result. */
    Map<String, float[]> getVectors(List<String> keys);

    void putVectors(Map<String, float[]> vectors, Duration ttl);
}
