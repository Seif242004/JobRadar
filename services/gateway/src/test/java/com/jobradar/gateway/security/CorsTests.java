package com.jobradar.gateway.security;

import com.jobradar.gateway.support.GatewayTestSupport;
import com.jobradar.gateway.support.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

class CorsTests extends GatewayTestSupport {

    private static final String WEB_APP = "http://localhost:5173";

    @Test
    void answersPreflightFromTheWebApp() {
        client.options().uri("/api/applications")
                .header(HttpHeaders.ORIGIN, WEB_APP)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, WEB_APP)
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true")
                .expectHeader().exists(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS);
    }

    @Test
    void refusesPreflightFromOtherOrigins() {
        client.options().uri("/api/applications")
                .header(HttpHeaders.ORIGIN, "https://evil.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }

    @Test
    void exposesTheRequestIdToTheWebApp() {
        client.get().uri("/api/matches")
                .header(HttpHeaders.ORIGIN, WEB_APP)
                .header(HttpHeaders.AUTHORIZATION, bearer(TestTokens.user("user-1")))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, WEB_APP)
                .expectHeader().value(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                        exposed -> org.assertj.core.api.Assertions.assertThat(exposed).contains("X-Request-Id"));
    }

    @Test
    void letsTheWebAppReadA401() {
        client.get().uri("/api/matches")
                .header(HttpHeaders.ORIGIN, WEB_APP)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, WEB_APP);
    }
}
