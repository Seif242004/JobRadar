package com.jobradar.gateway.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.gateway.config.GatewayProperties.Bucket;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class LocalRateLimiterTest {

    private final AtomicLong time = new AtomicLong();
    /** One token a second, three a request, ten at most: like the public auth endpoints, smaller. */
    private final LocalRateLimiter limiter = new LocalRateLimiter(new Bucket(1, 10, 3), time::get);

    private boolean allowed(String client) {
        return limiter.isAllowed("route", client).block().isAllowed();
    }

    @Test
    void allowsABurstThenRefusesUntilTokensAreBack() {
        assertThat(allowed("a")).isTrue();
        assertThat(allowed("a")).isTrue();
        assertThat(allowed("a")).isTrue();
        assertThat(allowed("a")).isFalse();

        time.addAndGet(2_000_000_000L);
        assertThat(allowed("a")).isTrue();
        assertThat(allowed("a")).isFalse();
    }

    @Test
    void everyClientHasItsOwnBucket() {
        for (int i = 0; i < 4; i++) {
            allowed("a");
        }

        assertThat(allowed("a")).isFalse();
        assertThat(allowed("b")).isTrue();
    }

    @Test
    void saysWhatIsLeftLikeRedisDoes() {
        assertThat(limiter.isAllowed("route", "a").block().getHeaders())
                .containsEntry("X-RateLimit-Remaining", "7")
                .containsEntry("X-RateLimit-Burst-Capacity", "10");
    }

    @Test
    void forgetsTheClientsUnusedForLongest() {
        for (int i = 0; i < 4; i++) {
            allowed("first");
        }
        for (int i = 0; i < LocalRateLimiter.MAX_CLIENTS; i++) {
            allowed("client " + i);
        }

        assertThat(allowed("first")).isTrue();
    }
}
