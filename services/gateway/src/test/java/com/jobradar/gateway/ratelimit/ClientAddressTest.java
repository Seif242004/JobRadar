package com.jobradar.gateway.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;

class ClientAddressTest {

    private final ClientAddress address = new ClientAddress(ip -> ip.startsWith("10."));

    @Test
    void usesThePeerWhenItIsNotAProxy() {
        MockServerHttpRequest request = from("198.51.100.4").header("X-Forwarded-For", "203.0.113.9").build();

        assertThat(address.of(request)).isEqualTo("198.51.100.4");
    }

    @Test
    void stepsBackThroughTrustedProxies() {
        MockServerHttpRequest request = from("10.0.0.2")
                .header("X-Forwarded-For", "203.0.113.9, 10.0.0.7")
                .build();

        assertThat(address.of(request)).isEqualTo("203.0.113.9");
    }

    @Test
    void stopsAtTheFirstUntrustedHop() {
        MockServerHttpRequest request = from("10.0.0.2")
                .header("X-Forwarded-For", "6.6.6.6", "198.51.100.4")
                .build();

        assertThat(address.of(request)).isEqualTo("198.51.100.4");
    }

    @Test
    void keepsTheProxyWhenItForwardedNothing() {
        assertThat(address.of(from("10.0.0.2").build())).isEqualTo("10.0.0.2");
    }

    @Test
    void reportsUnknownWithoutAPeer() {
        assertThat(address.of(MockServerHttpRequest.get("/").build())).isEqualTo("unknown");
    }

    private static MockServerHttpRequest.BaseBuilder<?> from(String peer) {
        return MockServerHttpRequest.get("/api/auth/login").remoteAddress(new InetSocketAddress(peer, 50000));
    }
}
