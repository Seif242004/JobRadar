package com.jobradar.gateway.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

class ClientKeyResolverTest {

    private final ClientAddress loopbackIsProxy = new ClientAddress(address -> address.startsWith("127."));

    @Test
    void usesTheJwtSubjectForSignedInCalls() {
        ServerWebExchange exchange = exchangeFrom("198.51.100.4", jwt("user-7"));

        assertThat(ClientKeyResolver.userOrIp(loopbackIsProxy).resolve(exchange).block()).isEqualTo("user:user-7");
        assertThat(ClientKeyResolver.ip(loopbackIsProxy).resolve(exchange).block()).isEqualTo("ip:198.51.100.4");
    }

    @Test
    void fallsBackToTheAddressForAnonymousCalls() {
        ServerWebExchange exchange = exchangeFrom("198.51.100.4", null);

        assertThat(ClientKeyResolver.userOrIp(loopbackIsProxy).resolve(exchange).block()).isEqualTo("ip:198.51.100.4");
    }

    @Test
    void ignoresPrincipalsThatAreNotVerifiedTokens() {
        ServerWebExchange exchange = exchangeFrom("198.51.100.4",
                new UsernamePasswordAuthenticationToken("someone", "secret"));

        assertThat(ClientKeyResolver.userOrIp(loopbackIsProxy).resolve(exchange).block()).isEqualTo("ip:198.51.100.4");
    }

    private static JwtAuthenticationToken jwt(String subject) {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject(subject)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build();
        return new JwtAuthenticationToken(jwt, List.of());
    }

    private static ServerWebExchange exchangeFrom(String address, Principal principal) {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/matches")
                .remoteAddress(new InetSocketAddress(address, 40000)));
        return principal == null ? exchange : exchange.mutate().principal(Mono.just(principal)).build();
    }
}
