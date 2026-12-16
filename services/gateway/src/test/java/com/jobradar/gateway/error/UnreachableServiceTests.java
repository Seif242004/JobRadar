package com.jobradar.gateway.error;

import com.jobradar.gateway.routing.Backend;
import com.jobradar.gateway.support.StubBackends;
import com.jobradar.gateway.support.TestTokens;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.data.redis.url=redis://localhost:1",
    "management.tracing.export.enabled=false"
})
@AutoConfigureWebTestClient
class UnreachableServiceTests {

    @Autowired
    WebTestClient client;

    @DynamicPropertySource
    static void backends(DynamicPropertyRegistry registry) {
        StubBackends.register(registry, Set.of(Backend.APPLICATION));
    }

    @Test
    void answers503ProblemWhenTheServiceIsDown() {
        client.get().uri("/api/applications")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.user("user-1"))
                .exchange()
                .expectStatus().isEqualTo(503)
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectHeader().exists("X-Request-Id")
                .expectBody()
                .jsonPath("$.type").isEqualTo("https://jobradar.dev/problems/service-unavailable")
                .jsonPath("$.status").isEqualTo(503)
                .jsonPath("$.instance").isEqualTo("/api/applications")
                .jsonPath("$.requestId").exists()
                .jsonPath("$.detail").value(detail -> org.assertj.core.api.Assertions.assertThat((String) detail)
                        .doesNotContain("localhost"));
    }

    @Test
    void answers503ForWritesWithoutRetryingThem() {
        client.post().uri("/api/applications")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.user("user-1"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isEqualTo(503);
    }

    @Test
    void answers404ProblemForUnknownEndpoints() {
        client.get().uri("/api/nothing-here")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.user("user-1"))
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.type").isEqualTo("https://jobradar.dev/problems/not-found");
    }

    @Test
    void otherServicesKeepWorking() {
        client.get().uri("/api/matches")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.user("user-1"))
                .exchange()
                .expectStatus().isOk();
    }
}
