package com.jobradar.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.gateway.ratelimit.ClientAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

class RouteVisitorFilterTest {

    private static final String KEY = "an-invented-key-of-32-characters";
    private static final String CLOUDFLARE = "2a06:98c0:3600::103";

    private final ClientAddress clientAddress = new ClientAddress(address -> address.startsWith("10."));

    @Test
    void believesTheWorkerThatKnowsTheKey() {
        ServerHttpRequest request = run(KEY, call().header(RouteVisitorFilter.VISITOR, "203.0.113.9")
                .header(RouteVisitorFilter.KEY, KEY));

        assertThat(clientAddress.of(request)).isEqualTo("203.0.113.9");
        assertThat(request.getHeaders().headerNames())
                .doesNotContain(RouteVisitorFilter.VISITOR, RouteVisitorFilter.KEY);
    }

    @Test
    void takesAnIpv6Visitor() {
        ServerHttpRequest request = run(KEY, call().header(RouteVisitorFilter.VISITOR, "2001:db8:0:12::")
                .header(RouteVisitorFilter.KEY, KEY));

        assertThat(clientAddress.of(request)).isEqualTo("2001:db8:0:12::");
    }

    @Test
    void ignoresAnyoneElseWhoNamesAVisitor() {
        for (String shown : new String[] {"", "a-guess", KEY + "x", KEY.substring(1)}) {
            ServerHttpRequest request = run(KEY, call().header(RouteVisitorFilter.VISITOR, "203.0.113.9")
                    .header(RouteVisitorFilter.KEY, shown));

            assertThat(clientAddress.of(request)).as("key '%s'", shown).isEqualTo(CLOUDFLARE);
            assertThat(request.getHeaders().headerNames())
                    .doesNotContain(RouteVisitorFilter.VISITOR, RouteVisitorFilter.KEY);
        }
        assertThat(clientAddress.of(run(KEY, call().header(RouteVisitorFilter.VISITOR, "203.0.113.9"))))
                .isEqualTo(CLOUDFLARE);
    }

    @Test
    void believesNobodyWithoutAKeyOrWithAShortOne() {
        for (String configured : new String[] {"", " ", "short"}) {
            ServerHttpRequest request = run(configured, call().header(RouteVisitorFilter.VISITOR, "203.0.113.9")
                    .header(RouteVisitorFilter.KEY, configured));

            assertThat(clientAddress.of(request)).isEqualTo(CLOUDFLARE);
        }
    }

    @Test
    void takesNothingButAnAddress() {
        ServerHttpRequest request = run(KEY, call().header(RouteVisitorFilter.VISITOR, "someone, 10.0.0.1")
                .header(RouteVisitorFilter.KEY, KEY));

        assertThat(clientAddress.of(request)).isEqualTo(CLOUDFLARE);
    }

    /** As Render hands a call from Cloudflare on: its own proxy in front, Cloudflare's address in the list. */
    private static MockServerHttpRequest.BaseBuilder<?> call() {
        return MockServerHttpRequest.get("/api/auth/login").remoteAddress(new InetSocketAddress("10.0.0.2", 50000))
                .header("X-Forwarded-For", CLOUDFLARE);
    }

    private static ServerHttpRequest run(String key, MockServerHttpRequest.BaseBuilder<?> request) {
        AtomicReference<ServerHttpRequest> seen = new AtomicReference<>();
        new RouteVisitorFilter(key).filter(MockServerWebExchange.from(request.build()), next -> {
            seen.set(next.getRequest());
            return Mono.empty();
        }).block();
        return seen.get();
    }
}
