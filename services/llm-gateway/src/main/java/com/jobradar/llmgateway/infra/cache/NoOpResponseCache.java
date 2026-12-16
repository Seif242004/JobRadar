package com.jobradar.llmgateway.infra.cache;

import com.jobradar.llmgateway.application.port.ResponseCache;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Used when caching is switched off or no Redis client is configured. */
public class NoOpResponseCache implements ResponseCache {

    @Override
    public Optional<CachedChat> getChat(String key) {
        return Optional.empty();
    }

    @Override
    public void putChat(String key, CachedChat value, Duration ttl) {}

    @Override
    public Map<String, float[]> getVectors(List<String> keys) {
        return Map.of();
    }

    @Override
    public void putVectors(Map<String, float[]> vectors, Duration ttl) {}
}
