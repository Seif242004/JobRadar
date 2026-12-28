package com.jobradar.gateway.routing;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.gateway.support.Echo;
import com.jobradar.gateway.support.GatewayTestSupport;
import com.jobradar.gateway.support.StubBackends;
import com.jobradar.gateway.support.TestTokens;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

// Loopback is not a trusted proxy here, so client-sent X-Forwarded-For must be replaced.
@TestPropertySource(properties = "jobradar.gateway.trusted-proxies=192\\.0\\.2\\.1")
class RoutingTests extends GatewayTestSupport {

    private static final String TOKEN = TestTokens.user("user-1");

    @LocalServerPort
    int port;

    @ParameterizedTest(name = "{0} -> {1} {2}")
    @CsvSource({
        "/api/users/me,                    IDENTITY,     /users/me",
        "/api/invites,                     IDENTITY,     /invites",
        "/api/invites?limit=5,             IDENTITY,     /invites",
        "/api/profile/me,                  PROFILE,      /profiles/me",
        "/api/profile,                     PROFILE,      /profiles",
        "/api/postings/42,                 INGESTION,    /postings/42",
        "/api/sources,                     INGESTION,    /sources",
        "/api/matches/feed,                MATCHING,     /matches/feed",
        "/api/search,                      MATCHING,     /search",
        "/api/cv/7/pdf,                    TAILORING,    /cv-versions/7/pdf",
        "/api/ats/score,                   TAILORING,    /ats/score",
        "/api/cv-plan,                     TAILORING,    /cv-plan",
        "/api/cv-line,                     TAILORING,    /cv-line",
        "/api/cold-email,                  TAILORING,    /cold-email",
        "/api/cv-render,                   TAILORING,    /cv-render",
        "/api/applications/9/events,       APPLICATION,  /applications/9/events",
        "/api/notifications,               NOTIFICATION, /notifications",
        "/api/channels/ntfy,               NOTIFICATION, /channels/ntfy",
        "/api/agent/tools,                 AGENT,        /tools",
        "/api/agent,                       AGENT,        /conversations",
        "/api/agent/abc/messages,          AGENT,        /conversations/abc/messages",
        "/api/llm/usage,                   LLM_GATEWAY,  /v1/usage"
    })
    void routesEveryPublicPathToItsService(String publicPath, String service, String servicePath) {
        Echo echo = echoOf(getAs(TOKEN, publicPath));

        assertThat(echo.service()).isEqualTo(service);
        assertThat(echo.path()).isEqualTo(servicePath);
    }

    @Test
    void keepsTheQueryStringAndTheBody() {
        // A ready-made URI, so the test client does not encode the % a second time.
        Echo get = echoOf(client.get().uri(URI.create("http://localhost:" + port + "/api/search?q=java%20developer&limit=20"))
                .header(HttpHeaders.AUTHORIZATION, bearer(TOKEN))
                .exchange());
        assertThat(get.path()).isEqualTo("/search");
        assertThat(get.query()).isEqualTo("q=java%20developer&limit=20");

        Echo post = echoOf(client.post().uri("/api/applications")
                .header(HttpHeaders.AUTHORIZATION, bearer(TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"postingId\":\"p-1\"}")
                .exchange());
        assertThat(post.method()).isEqualTo("POST");
        assertThat(post.body()).isEqualTo("{\"postingId\":\"p-1\"}");
    }

    @Test
    void doesNotMatchPathsThatOnlyShareAPrefix() {
        getAs(TOKEN, "/api/cvs").expectStatus().isNotFound();
        getAs(TOKEN, "/api/llm/usage/extra").expectStatus().isNotFound();
        getAs(TOKEN, "/api/unknown").expectStatus().isNotFound();
    }

    @Test
    void forwardsTheAccessTokenUnchanged() {
        Echo echo = echoOf(getAs(TOKEN, "/api/matches"));

        assertThat(echo.header(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer " + TOKEN);
    }

    @Test
    void routesAuthCallsWithoutATokenAndWithoutForwardingOne() {
        Echo anonymous = echoOf(client.post().uri("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange());
        assertThat(anonymous.service()).isEqualTo("IDENTITY");
        assertThat(anonymous.path()).isEqualTo("/auth/login");

        Echo staleToken = echoOf(client.post().uri("/api/auth/refresh")
                .header(HttpHeaders.AUTHORIZATION, bearer(TestTokens.expired("user-1")))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange());
        assertThat(staleToken.path()).isEqualTo("/auth/refresh");
        assertThat(staleToken.header(HttpHeaders.AUTHORIZATION)).isNull();
    }

    @Test
    void stripsClientSuppliedIdentityHeaders() {
        Echo echo = echoOf(client.get().uri("/api/profile/me")
                .header(HttpHeaders.AUTHORIZATION, bearer(TOKEN))
                .header("X-User-Id", "someone-else")
                .header("x-user-roles", "ADMIN")
                .header("X-USER-EMAIL", "admin@jobradar.test")
                .header("X-Custom", "kept")
                .exchange());

        assertThat(echo.headers()).doesNotContainKeys("x-user-id", "x-user-roles", "x-user-email");
        assertThat(echo.header("X-Custom")).isEqualTo("kept");
    }

    @Test
    void stripsIdentityHeadersOnPublicRoutesToo() {
        Echo echo = echoOf(client.post().uri("/api/auth/login")
                .header("X-User-Id", "someone-else")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange());

        assertThat(echo.headers()).doesNotContainKey("x-user-id");
    }

    @Test
    void addsARequestIdAndEchoesIt() {
        var result = getAs(TOKEN, "/api/postings")
                .expectStatus().isOk()
                .expectBody(Echo.class).returnResult();

        String echoed = result.getResponseHeaders().getFirst("X-Request-Id");
        assertThat(echoed).matches("[0-9a-f-]{36}");
        assertThat(result.getResponseBody().header("X-Request-Id")).isEqualTo(echoed);
    }

    @Test
    void keepsAWellFormedRequestIdFromTheClient() {
        var result = client.get().uri("/api/postings")
                .header(HttpHeaders.AUTHORIZATION, bearer(TOKEN))
                .header("X-Request-Id", "web-1234.abc_DEF")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Request-Id", "web-1234.abc_DEF")
                .expectBody(Echo.class).returnResult();

        assertThat(result.getResponseBody().header("X-Request-Id")).isEqualTo("web-1234.abc_DEF");
    }

    @Test
    void replacesAMalformedRequestId() {
        var result = client.get().uri("/api/postings")
                .header(HttpHeaders.AUTHORIZATION, bearer(TOKEN))
                .header("X-Request-Id", "evil id\twith spaces")
                .exchange()
                .expectStatus().isOk()
                .expectBody(Echo.class).returnResult();

        String forwarded = result.getResponseBody().header("X-Request-Id");
        assertThat(forwarded).matches("[0-9a-f-]{36}");
        assertThat(result.getResponseHeaders().getFirst("X-Request-Id")).isEqualTo(forwarded);
    }

    @Test
    void replacesForwardedForFromAnUntrustedClient() {
        Echo echo = echoOf(client.post().uri("/api/auth/login")
                .header("X-Forwarded-For", "203.0.113.66")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange());

        assertThat(echo.header("X-Forwarded-For")).doesNotContain("203.0.113.66").contains("127.0.0.1");
    }

    @Test
    void streamsServerSentEventsWithoutBuffering() {
        Flux<String> events = client.get().uri("/api/notifications/stream")
                .header(HttpHeaders.AUTHORIZATION, bearer(TOKEN))
                .accept(MediaType.TEXT_EVENT_STREAM)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM)
                .returnResult(String.class)
                .getResponseBody();

        // The stub sends the second event only after SECOND_EVENT_DELAY; the first must arrive long before.
        StepVerifier.create(events)
                .expectNext("first")
                .thenCancel()
                .verify(StubBackends.SECOND_EVENT_DELAY.minus(Duration.ofSeconds(1)));
    }
}
