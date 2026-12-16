package com.jobradar.gateway.ratelimit;

import com.jobradar.gateway.support.StubBackends;
import com.jobradar.gateway.support.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * The real Redis token buckets behind the routes.
 *
 * <p>Each user call costs 10 tokens and the bucket refills 1 token a second, so a slow CI runner
 * would need 10 seconds between calls before a refill could hide the limit. (With 1 token per
 * call it flaked whenever the four calls took longer than a second.)
 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "jobradar.gateway.rate-limit.user.replenish-rate=1",
    "jobradar.gateway.rate-limit.user.burst-capacity=30",
    "jobradar.gateway.rate-limit.user.requested-tokens=10",
    "jobradar.gateway.rate-limit.auth.burst-capacity=6",
    "jobradar.gateway.rate-limit-timeout=PT2S",
    "management.tracing.export.enabled=false"
})
@AutoConfigureWebTestClient
class GatewayRateLimitIT {

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);

    @Autowired
    WebTestClient client;

    @DynamicPropertySource
    static void backends(DynamicPropertyRegistry registry) {
        StubBackends.register(registry);
    }

    @Test
    void limitsEachUserWithTheirOwnBucket() {
        // The first call through a fresh context is slow; spend it on someone else's bucket.
        get(TestTokens.user("warm-up-user")).expectStatus().isOk();
        String token = TestTokens.user("bucket-user");
        for (int i = 0; i < 3; i++) {
            get(token).expectStatus().isOk().expectHeader().exists("X-RateLimit-Remaining");
        }
        get(token).expectStatus().isEqualTo(429);
        get(TestTokens.user("other-user")).expectStatus().isOk();
    }

    @Test
    void limitsAuthCallsPerAddressAtThreeTokensEach() {
        login("198.51.100.20").expectStatus().isOk();
        login("198.51.100.20").expectStatus().isOk();
        login("198.51.100.20").expectStatus().isEqualTo(429);
        login("198.51.100.21").expectStatus().isOk();
    }

    private WebTestClient.ResponseSpec get(String token) {
        return client.get().uri("/api/matches").header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange();
    }

    private WebTestClient.ResponseSpec login(String clientAddress) {
        return client.post().uri("/api/auth/login")
                .header("X-Forwarded-For", clientAddress)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange();
    }
}
