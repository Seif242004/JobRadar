package com.jobradar.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

class RequestIdFilterTest {

    private final RequestIdFilter filter = new RequestIdFilter();

    @Test
    void generatesAnIdAndPutsItOnRequestResponseAndExchange() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/matches"));

        ServerWebExchange forwarded = run(exchange);
        exchange.getResponse().setComplete().block();

        String id = forwarded.getRequest().getHeaders().getFirst(RequestIdFilter.HEADER);
        assertThat(id).matches("[0-9a-f-]{36}");
        assertThat(exchange.getResponse().getHeaders().getFirst(RequestIdFilter.HEADER)).isEqualTo(id);
        assertThat((String) forwarded.getAttribute(RequestIdFilter.ATTRIBUTE)).isEqualTo(id);
    }

    @Test
    void keepsAWellFormedClientId() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/matches")
                .header(RequestIdFilter.HEADER, "abc-123_x.y"));

        assertThat(run(exchange).getRequest().getHeaders().getFirst(RequestIdFilter.HEADER)).isEqualTo("abc-123_x.y");
    }

    @Test
    void replacesIdsThatCouldForgeLogLines() {
        assertThat(RequestIdFilter.accepted("ok\nlevel=ERROR")).isNotEqualTo("ok\nlevel=ERROR");
        assertThat(RequestIdFilter.accepted("x".repeat(129))).hasSize(36);
        assertThat(RequestIdFilter.accepted("")).hasSize(36);
        assertThat(RequestIdFilter.accepted(null)).hasSize(36);
        assertThat(RequestIdFilter.accepted("x".repeat(128))).hasSize(128);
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
