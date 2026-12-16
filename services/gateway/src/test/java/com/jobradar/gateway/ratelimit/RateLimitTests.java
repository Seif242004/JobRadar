package com.jobradar.gateway.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.gateway.ratelimit.RateLimitConfig.RateLimiters;
import com.jobradar.gateway.support.CountingRateLimiter;
import com.jobradar.gateway.support.GatewayTestSupport;
import com.jobradar.gateway.support.TestTokens;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;

/** The routes' rate limiting with in-memory buckets in place of Redis (see GatewayRateLimitIT for Redis). */
@Import(RateLimitTests.Buckets.class)
class RateLimitTests extends GatewayTestSupport {

    @Autowired
    @Qualifier("testUserBucket")
    CountingRateLimiter userBucket;

    @Autowired
    @Qualifier("testAuthBucket")
    CountingRateLimiter authBucket;

    @BeforeEach
    void emptyBuckets() {
        userBucket.reset();
        authBucket.reset();
    }

    @Test
    void limitsSignedInUsersByTheirSubject() {
        String token = TestTokens.user("user-42");
        getAs(token, "/api/matches").expectStatus().isOk().expectHeader().valueEquals("X-RateLimit-Remaining", "2");
        getAs(token, "/api/matches").expectStatus().isOk();
        getAs(token, "/api/matches").expectStatus().isOk();
        getAs(token, "/api/matches").expectStatus().isEqualTo(429).expectHeader().exists("X-Request-Id");

        getAs(TestTokens.user("user-43"), "/api/matches").expectStatus().isOk();
        assertThat(userBucket.keys()).startsWith("user:user-42").contains("user:user-43");
        assertThat(authBucket.keys()).isEmpty();
    }

    @Test
    void limitsAuthCallsByClientAddressWithTheStricterBucket() {
        for (int i = 0; i < 2; i++) {
            login("203.0.113.7").expectStatus().isOk();
        }
        login("203.0.113.7").expectStatus().isEqualTo(429);
        login("203.0.113.8").expectStatus().isOk();

        // Loopback is a trusted proxy by default, so the address it forwards is the client's.
        assertThat(authBucket.keys()).containsExactly("ip:203.0.113.7", "ip:203.0.113.7", "ip:203.0.113.7",
                "ip:203.0.113.8");
        assertThat(userBucket.keys()).isEmpty();
    }

    private org.springframework.test.web.reactive.server.WebTestClient.ResponseSpec login(String clientAddress) {
        return client.post().uri("/api/auth/login")
                .header("X-Forwarded-For", clientAddress)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Buckets {

        @Bean
        CountingRateLimiter testUserBucket() {
            return new CountingRateLimiter(3);
        }

        @Bean
        CountingRateLimiter testAuthBucket() {
            return new CountingRateLimiter(2);
        }

        @Bean
        @Primary
        RateLimiters testRateLimiters(@Qualifier("testUserBucket") CountingRateLimiter user,
                @Qualifier("testAuthBucket") CountingRateLimiter auth) {
            Duration timeout = Duration.ofSeconds(1);
            return new RateLimiters(
                    new FailOpenRateLimiter("user", user, timeout, Duration.ofMinutes(1), Clock.systemUTC()),
                    new FailOpenRateLimiter("auth", auth, timeout, Duration.ofMinutes(1), Clock.systemUTC()));
        }
    }
}
