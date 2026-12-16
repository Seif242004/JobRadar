package com.jobradar.matching.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jobradar.matching.infra.http.ServiceTokenInterceptor;
import com.jobradar.starter.client.BearerTokenInterceptor;
import com.jobradar.starter.client.ServiceTokenProvider;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.client.RestClient;

/**
 * Matching's downstreams ({@code /internal/**}, llm-gateway, ranker) answer a user's token with 403, so
 * every client must send the service token even when the call happens inside a user's request. The
 * ranker runs on uvicorn, which rejects the JDK client's default h2c upgrade, so calls stay on HTTP/1.1.
 */
class HttpClientsConfigTest {

    private HttpServer server;
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> upgrade = new AtomicReference<>("unset");
    private final AtomicReference<String> protocol = new AtomicReference<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            upgrade.set(exchange.getRequestHeaders().getFirst("Upgrade"));
            protocol.set(exchange.getProtocol());
            byte[] out = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
        SecurityContextHolder.clearContext();
    }

    @Test
    void aCallInsideAUsersRequestCarriesTheServiceTokenNotTheUsers() {
        signInAsAUser();
        ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
        when(provider.token()).thenReturn("service-token");
        // The builder as the starter configures it: it would forward the user's token.
        var builder = RestClient.builder().requestInterceptor(new BearerTokenInterceptor(Optional.of(provider)));

        RestClient client = HttpClientsConfig.client(builder, new ServiceTokenInterceptor(Optional.of(provider)),
                baseUri(), Duration.ofSeconds(2), Duration.ofSeconds(2));
        client.get().uri("/internal/profiles/{id}", "u").retrieve().toBodilessEntity();

        assertThat(authorization.get()).isEqualTo("Bearer service-token");
    }

    @Test
    void postsWithPlainHttp11AndNoUpgradeHeader() {
        RestClient client = HttpClientsConfig.client(RestClient.builder(),
                new ServiceTokenInterceptor(Optional.empty()), baseUri(), Duration.ofSeconds(2),
                Duration.ofSeconds(5));

        client.post().uri("/score").contentType(MediaType.APPLICATION_JSON).body("{\"rows\":[]}")
                .retrieve().toBodilessEntity();

        assertThat(upgrade.get()).isNull();
        assertThat(protocol.get()).isEqualTo("HTTP/1.1");
    }

    private URI baseUri() {
        return URI.create("http://localhost:" + server.getAddress().getPort());
    }

    private static void signInAsAUser() {
        Jwt jwt = Jwt.withTokenValue("user-token").header("alg", "none")
                .subject("0190a5b2-0000-7000-8000-000000000001").issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }
}
