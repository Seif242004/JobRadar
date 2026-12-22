package com.jobradar.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class RequestSizeLimitFilterTest {

    private final RequestSizeLimitFilter filter = new RequestSizeLimitFilter();

    @Test
    void passesABodyUnderTheLimit() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.post("/api/profile/import")
                .contentLength(1024).body("x".repeat(1024)));
        assertThat(run(exchange)).isSameAs(exchange);
    }

    @Test
    void refusesADeclaredLengthOverTheLimitBeforeReadingIt() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.post("/api/profile/import")
                .contentLength(RequestSizeLimitFilter.MAX_BODY_BYTES + 1).body("{}"));
        assertThatThrownBy(() -> run(exchange))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE));
    }

    @Test
    void cutsOffAChunkedBodyOnceItPassesTheLimit() {
        DefaultDataBufferFactory buffers = DefaultDataBufferFactory.sharedInstance;
        byte[] chunk = new byte[1024 * 1024];
        Flux<DataBuffer> body = Flux.range(0, 9).map(i -> buffers.wrap(chunk));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/profile/import").body(body));

        ServerWebExchange forwarded = run(exchange);
        AtomicLong read = new AtomicLong();
        assertThatThrownBy(() -> forwarded.getRequest().getBody()
                        .doOnNext(b -> read.addAndGet(b.readableByteCount())).blockLast())
                .isInstanceOf(ResponseStatusException.class);
        assertThat(read.get()).isLessThanOrEqualTo(RequestSizeLimitFilter.MAX_BODY_BYTES);
    }

    @Test
    void aSmallChunkedBodyGoesThroughWhole() {
        DefaultDataBufferFactory buffers = DefaultDataBufferFactory.sharedInstance;
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.post("/api/x")
                .body(Flux.just(buffers.wrap("hello".getBytes(StandardCharsets.UTF_8)))));
        String body = run(exchange).getRequest().getBody()
                .map(b -> b.toString(StandardCharsets.UTF_8)).blockFirst();
        assertThat(body).isEqualTo("hello");
    }

    @Test
    void runsAfterIdentityStrippingAndBeforeRequestIds() {
        assertThat(filter.getOrder()).isGreaterThan(IdentityHeaderStrippingFilter.ORDER)
                .isLessThan(RequestIdFilter.ORDER);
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
