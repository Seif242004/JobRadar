package com.jobradar.gateway.ratelimit;

import com.jobradar.gateway.support.GatewayTestSupport;
import com.jobradar.gateway.support.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

/** The gateway without any Redis, the way JobRadar lite starts it. */
@TestPropertySource(properties = {
    "jobradar.gateway.rate-limit-store=memory",
    "jobradar.gateway.rate-limit.user.burst-capacity=2",
    "jobradar.gateway.rate-limit.user.replenish-rate=1",
    "jobradar.gateway.rate-limit.auth.burst-capacity=3",
    "jobradar.gateway.rate-limit.auth.replenish-rate=1",
    "spring.autoconfigure.exclude=org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration,"
            + "org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration,"
            + "org.springframework.cloud.gateway.config.GatewayRedisAutoConfiguration"
})
class LocalRateLimitTests extends GatewayTestSupport {

    @Test
    void limitsUsersAndSignInsInThisProcess() {
        String token = TestTokens.user("user-1");
        getAs(token, "/api/matches").expectStatus().isOk().expectHeader().valueEquals("X-RateLimit-Remaining", "1");
        getAs(token, "/api/matches").expectStatus().isOk();
        getAs(token, "/api/matches").expectStatus().isEqualTo(429);
        getAs(TestTokens.user("user-2"), "/api/matches").expectStatus().isOk();

        login().isOk();
        login().isEqualTo(429);
    }

    private org.springframework.test.web.reactive.server.StatusAssertions login() {
        return client.post().uri("/api/auth/login").contentType(MediaType.APPLICATION_JSON).bodyValue("{}")
                .exchange().expectStatus();
    }
}
