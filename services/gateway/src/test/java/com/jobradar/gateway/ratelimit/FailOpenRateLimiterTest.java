package com.jobradar.gateway.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter.Response;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class FailOpenRateLimiterTest {

    private static FailOpenRateLimiter limiter(RateLimiter<?> delegate) {
        return new FailOpenRateLimiter("test", delegate, Duration.ofMillis(200), Duration.ofMinutes(1),
                Clock.systemUTC());
    }

    @Test
    void passesRedisAnswersThrough() {
        Response denied = new Response(false, Map.of(RedisRateLimiter.REMAINING_HEADER, "0"));
        Response allowed = new Response(true, Map.of(RedisRateLimiter.REMAINING_HEADER, "7"));

        StepVerifier.create(limiter(new Fixed(Mono.just(denied))).isAllowed("route", "user:1"))
                .assertNext(response -> assertThat(response.isAllowed()).isFalse())
                .verifyComplete();
        StepVerifier.create(limiter(new Fixed(Mono.just(allowed))).isAllowed("route", "user:1"))
                .assertNext(response -> assertThat(response.getHeaders()).containsEntry("X-RateLimit-Remaining", "7"))
                .verifyComplete();
    }

    @Test
    void allowsWhenRedisFails() {
        StepVerifier.create(limiter(new Fixed(Mono.error(new IllegalStateException("connection refused"))))
                        .isAllowed("route", "ip:1.2.3.4"))
                .assertNext(response -> assertThat(response.isAllowed()).isTrue())
                .verifyComplete();
    }

    @Test
    void allowsWhenRedisIsTooSlow() {
        StepVerifier.create(limiter(new Fixed(Mono.never())).isAllowed("route", "ip:1.2.3.4"))
                .assertNext(response -> assertThat(response.isAllowed()).isTrue())
                .verifyComplete();
    }

    @Test
    void allowsWhenRedisGivesNoAnswer() {
        StepVerifier.create(limiter(new Fixed(Mono.empty())).isAllowed("route", "ip:1.2.3.4"))
                .assertNext(response -> assertThat(response.isAllowed()).isTrue())
                .verifyComplete();
    }

    @Test
    void recognizesRedisRateLimitersOwnFallbackAnswer() {
        Response fallback = new Response(true, Map.of(RedisRateLimiter.REMAINING_HEADER, "-1"));

        assertThat(FailOpenRateLimiter.isFallback(fallback)).isTrue();
        assertThat(FailOpenRateLimiter.isFallback(new Response(true, Map.of(RedisRateLimiter.REMAINING_HEADER, "0"))))
                .isFalse();
        StepVerifier.create(limiter(new Fixed(Mono.just(fallback))).isAllowed("route", "user:1"))
                .assertNext(response -> {
                    assertThat(response.isAllowed()).isTrue();
                    assertThat(response.getHeaders()).doesNotContainKey(RedisRateLimiter.REMAINING_HEADER);
                })
                .verifyComplete();
    }

    @Test
    void asksRedisOncePerRequest() {
        AtomicInteger calls = new AtomicInteger();
        RateLimiter<Object> counting = new Fixed(Mono.fromSupplier(() -> {
            calls.incrementAndGet();
            return new Response(true, Map.of());
        }));
        FailOpenRateLimiter limiter = limiter(counting);

        Mono<Response> decision = limiter.isAllowed("route", "user:1");
        assertThat(calls).hasValue(0);
        decision.block();
        assertThat(calls).hasValue(1);
    }

    private record Fixed(Mono<Response> answer) implements RateLimiter<Object> {

        @Override
        public Mono<Response> isAllowed(String routeId, String id) {
            return answer;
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
}
