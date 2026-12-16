package com.jobradar.gateway.ratelimit;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import reactor.core.publisher.Mono;

/**
 * Wraps a {@link RedisRateLimiter} so that a Redis outage never takes the API down: when Redis is
 * slow or unreachable the request is let through and a WARN is logged (at most once per
 * {@code warnEvery}, so an outage does not flood the logs).
 *
 * <p>{@code RedisRateLimiter} already allows requests when its script fails, but only logs that at
 * DEBUG and reports it with {@code X-RateLimit-Remaining: -1}; it also waits for the full Redis
 * command timeout. This wrapper bounds the wait with {@code timeout}, recognizes the {@code -1}
 * answer and makes the outage visible.
 */
public final class FailOpenRateLimiter implements RateLimiter<Object> {

    private static final Logger log = LoggerFactory.getLogger(FailOpenRateLimiter.class);

    private final String name;
    private final RateLimiter<?> delegate;
    private final Duration timeout;
    private final Duration warnEvery;
    private final Clock clock;
    private final AtomicReference<Instant> lastWarning = new AtomicReference<>(Instant.MIN);

    public FailOpenRateLimiter(String name, RateLimiter<?> delegate, Duration timeout, Duration warnEvery,
            Clock clock) {
        this.name = name;
        this.delegate = delegate;
        this.timeout = timeout;
        this.warnEvery = warnEvery;
        this.clock = clock;
    }

    @Override
    public Mono<Response> isAllowed(String routeId, String id) {
        return Mono.defer(() -> delegate.isAllowed(routeId, id))
                .timeout(timeout)
                .map(response -> {
                    if (isFallback(response)) {
                        warn(routeId, "Redis did not answer");
                        return allowed();
                    }
                    return response;
                })
                .onErrorResume(error -> {
                    warn(routeId, error.getClass().getSimpleName() + ": " + error.getMessage());
                    return Mono.just(allowed());
                })
                .switchIfEmpty(Mono.fromSupplier(() -> {
                    warn(routeId, "no answer");
                    return allowed();
                }));
    }

    /** RedisRateLimiter's own fail-open answer: allowed, with remaining tokens reported as -1. */
    static boolean isFallback(Response response) {
        return response.isAllowed()
                && "-1".equals(response.getHeaders().get(RedisRateLimiter.REMAINING_HEADER));
    }

    private static Response allowed() {
        return new Response(true, Map.of());
    }

    private void warn(String routeId, String reason) {
        Instant now = clock.instant();
        Instant previous = lastWarning.get();
        if (previous.plus(warnEvery).isAfter(now) || !lastWarning.compareAndSet(previous, now)) {
            return;
        }
        log.warn("Rate limiter '{}' is failing open for route {} because Redis is unavailable ({}); "
                + "requests are not rate limited until Redis is back", name, routeId, reason);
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
