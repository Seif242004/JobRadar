package com.jobradar.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

class IdentityHeaderStrippingFilterTest {

    private final IdentityHeaderStrippingFilter filter = new IdentityHeaderStrippingFilter();

    @Test
    void removesEveryXUserHeaderWhateverItsCase() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/matches")
                .header("X-User-Id", "1")
                .header("x-user-roles", "ADMIN")
                .header("X-USER-EMAIL", "a@b.c")
                .header("X-Userland", "kept: not an X-User- header")
                .header(HttpHeaders.AUTHORIZATION, "Bearer t"));

        HttpHeaders forwarded = run(exchange).getRequest().getHeaders();

        assertThat(forwarded.headerNames()).doesNotContain("X-User-Id", "x-user-roles", "X-USER-EMAIL");
        assertThat(forwarded.getFirst("X-Userland")).isNotNull();
        assertThat(forwarded.getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer t");
    }

    @Test
    void leavesCleanRequestsUntouched() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/matches"));

        assertThat(run(exchange)).isSameAs(exchange);
    }

    @Test
    void runsBeforeEverythingElse() {
        assertThat(filter.getOrder()).isLessThan(new RequestIdFilter().getOrder());
    }

    private ServerWebExchange run(ServerWebExchange exchange) {
        AtomicReference<ServerWebExchange> seen = new AtomicReference<>();
        filter.filter(exchange, next -> {
            seen.set(next);
            return Mono.empty();
        }).block();
        return seen.get();
    }
}
