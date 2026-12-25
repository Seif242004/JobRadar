package com.jobradar.gateway.ratelimit;

import com.jobradar.gateway.config.GatewayProperties.Bucket;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import reactor.core.publisher.Mono;

/**
 * The token buckets of {@link RedisRateLimiter}, kept in this process: for a deploy with a single gateway
 * and no Redis ({@code jobradar.gateway.rate-limit-store=memory}). There every request first tried to
 * reach the missing Redis, which cost more than the rest of the gateway's work, and was then let through
 * unlimited.
 */
final class LocalRateLimiter implements RateLimiter<Object> {

    /** Buckets kept; the one unused for longest goes first. A forgotten client starts with a full bucket. */
    static final int MAX_CLIENTS = 5_000;

    private static final class Tokens {
        private double left;
        private long at;
    }

    private final Bucket bucket;
    private final LongSupplier nanoTime;
    private final Map<String, Tokens> clients = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Tokens> eldest) {
            return size() > MAX_CLIENTS;
        }
    };

    LocalRateLimiter(Bucket bucket) {
        this(bucket, System::nanoTime);
    }

    LocalRateLimiter(Bucket bucket, LongSupplier nanoTime) {
        this.bucket = bucket;
        this.nanoTime = nanoTime;
    }

    @Override
    public Mono<Response> isAllowed(String routeId, String id) {
        return Mono.fromSupplier(() -> take(id));
    }

    private Response take(String id) {
        long now = nanoTime.getAsLong();
        boolean allowed;
        long left;
        synchronized (clients) {
            Tokens tokens = clients.get(id);
            if (tokens == null) {
                tokens = new Tokens();
                tokens.left = bucket.burstCapacity();
                clients.put(id, tokens);
            } else {
                double refill = (now - tokens.at) / 1e9 * bucket.replenishRate();
                tokens.left = Math.min(bucket.burstCapacity(), tokens.left + refill);
            }
            tokens.at = now;
            allowed = tokens.left >= bucket.requestedTokens();
            if (allowed) {
                tokens.left -= bucket.requestedTokens();
            }
            left = (long) tokens.left;
        }
        return new Response(allowed, Map.of(
                RedisRateLimiter.REMAINING_HEADER, Long.toString(left),
                RedisRateLimiter.REPLENISH_RATE_HEADER, Integer.toString(bucket.replenishRate()),
                RedisRateLimiter.BURST_CAPACITY_HEADER, Integer.toString(bucket.burstCapacity()),
                RedisRateLimiter.REQUESTED_TOKENS_HEADER, Integer.toString(bucket.requestedTokens())));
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
