package com.jobradar.gateway.support;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
import reactor.core.publisher.Mono;

/** Allows {@code limit} requests per (route, key) and records the keys it was asked about. */
public final class CountingRateLimiter implements RateLimiter<Object> {

    private final int limit;
    private final Map<String, AtomicInteger> counts = new ConcurrentHashMap<>();
    private final List<String> keys = new CopyOnWriteArrayList<>();

    public CountingRateLimiter(int limit) {
        this.limit = limit;
    }

    @Override
    public Mono<Response> isAllowed(String routeId, String id) {
        keys.add(id);
        int used = counts.computeIfAbsent(routeId + "|" + id, k -> new AtomicInteger()).incrementAndGet();
        int remaining = Math.max(limit - used, 0);
        return Mono.just(new Response(used <= limit, Map.of("X-RateLimit-Remaining", String.valueOf(remaining))));
    }

    public List<String> keys() {
        return List.copyOf(keys);
    }

    public void reset() {
        counts.clear();
        keys.clear();
    }

    @Override
    public Map<String, Object> getConfig() {
        return Map.of();
    }

    @Override
    public Class<Object> getConfigClass() {
        return Object.class;
    }

    @Override
    public Object newConfig() {
        return new Object();
    }
}
