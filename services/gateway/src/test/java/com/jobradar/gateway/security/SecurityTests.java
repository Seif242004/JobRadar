package com.jobradar.gateway.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.gateway.support.Echo;
import com.jobradar.gateway.support.GatewayTestSupport;
import com.jobradar.gateway.support.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.headers.TrustedProxies;
import org.springframework.http.HttpHeaders;

class SecurityTests extends GatewayTestSupport {

    @Value("${jobradar.gateway.trusted-proxies}")
    String defaultTrustedProxies;

    @Test
    void rejectsCallsWithoutAToken() {
        client.get().uri("/api/matches").exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().exists("X-Request-Id");
    }

    @Test
    void rejectsExpiredForeignAndForgedTokens() {
        getAs(TestTokens.expired("user-1"), "/api/matches").expectStatus().isUnauthorized();
        getAs(TestTokens.fromOtherIssuer("user-1"), "/api/matches").expectStatus().isUnauthorized();
        getAs(TestTokens.signedWithUnknownKey("user-1"), "/api/matches").expectStatus().isUnauthorized();
        getAs("not-a-jwt", "/api/matches").expectStatus().isUnauthorized();
    }

    @Test
    void rejectsBasicCredentials() {
        client.get().uri("/api/matches")
                .header(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void lets404sForUnknownPathsThroughOnlyWhenAuthenticated() {
        client.get().uri("/api/unknown").exchange().expectStatus().isUnauthorized();
        client.get().uri("/somewhere-else").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void leavesHealthAndInfoOpen() {
        client.get().uri("/actuator/health").exchange().expectStatus().isOk();
        client.get().uri("/actuator/health/liveness").exchange().expectStatus().isOk();
        client.get().uri("/actuator/info").exchange().expectStatus().isOk();
    }

    @Test
    void keepsOtherActuatorEndpointsClosed() {
        client.get().uri("/actuator/metrics").exchange().expectStatus().isUnauthorized();
        getAs(TestTokens.admin("admin-1"), "/actuator/metrics").expectStatus().isForbidden();
    }

    @Test
    void onlyAdminsReachTheAdminPages() {
        for (String path : new String[] {"/api/admin/overview", "/api/admin/people", "/api/sources/stats"}) {
            getAs(TestTokens.user("user-1"), path).expectStatus().isForbidden();
            assertThat(echoOf(getAs(TestTokens.admin("admin-1"), path)).path()).isEqualTo(path.substring("/api".length()));
        }
    }

    @Test
    void onlyAdminsMayRunASource() {
        client.post().uri("/api/sources/remotive/run")
                .header(HttpHeaders.AUTHORIZATION, bearer(TestTokens.user("user-1")))
                .exchange()
                .expectStatus().isForbidden();

        Echo echo = echoOf(client.post().uri("/api/sources/remotive/run")
                .header(HttpHeaders.AUTHORIZATION, bearer(TestTokens.admin("admin-1")))
                .exchange());
        assertThat(echo.path()).isEqualTo("/sources/remotive/run");

        Echo list = echoOf(getAs(TestTokens.user("user-1"), "/api/sources"));
        assertThat(list.path()).isEqualTo("/sources");
    }

    @Test
    void onlyAdminsMayPauseASource() {
        client.put().uri("/api/sources/remotive/paused")
                .header(HttpHeaders.AUTHORIZATION, bearer(TestTokens.user("user-1")))
                .bodyValue("{\"paused\":true}")
                .exchange()
                .expectStatus().isForbidden();

        Echo echo = echoOf(client.put().uri("/api/sources/remotive/paused")
                .header(HttpHeaders.AUTHORIZATION, bearer(TestTokens.admin("admin-1")))
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .bodyValue("{\"paused\":true}")
                .exchange());
        assertThat(echo.path()).isEqualTo("/sources/remotive/paused");
    }

    @Test
    void trustsOnlyPrivateNetworksAsProxiesByDefault() {
        TrustedProxies trusted = TrustedProxies.from(defaultTrustedProxies);

        assertThat(trusted.isTrusted("127.0.0.1")).isTrue();
        assertThat(trusted.isTrusted("10.0.3.7")).isTrue();
        assertThat(trusted.isTrusted("172.18.0.5")).isTrue();
        assertThat(trusted.isTrusted("192.168.1.10")).isTrue();
        assertThat(trusted.isTrusted("8.8.8.8")).isFalse();
        assertThat(trusted.isTrusted("172.32.0.1")).isFalse();
    }
}
