package com.jobradar.gateway.filter;

import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Refuses request bodies larger than {@link #MAX_BODY_BYTES} with 413 before they reach a service.
 * The services read JSON bodies into memory and the free deployment has 512 MB for everything, so one
 * oversized request could otherwise take the whole site down. The largest legitimate body is a CV PDF
 * upload (5 MB plus multipart framing).
 *
 * <p>A declared {@code Content-Length} is checked up front; a chunked body without one is counted as it
 * streams through and cut off once it passes the limit.
 */
@Component
public class RequestSizeLimitFilter implements WebFilter, Ordered {

    public static final long MAX_BODY_BYTES = 8L * 1024 * 1024;
    /** Right after the identity-header filter, before routing or security spend any work on the request. */
    public static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 5;

    private static final String REASON = "The request body is larger than " + (MAX_BODY_BYTES / (1024 * 1024))
            + " MB.";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        long declared = request.getHeaders().getContentLength();
        if (declared > MAX_BODY_BYTES) {
            return Mono.error(tooLarge());
        }
        if (declared >= 0) {
            return chain.filter(exchange);
        }
        // No length given (chunked): count the bytes as they arrive.
        ServerHttpRequest counted = new ServerHttpRequestDecorator(request) {
            @Override
            public Flux<DataBuffer> getBody() {
                long[] seen = {0};
                return super.getBody().handle((buffer, sink) -> {
                    seen[0] += buffer.readableByteCount();
                    if (seen[0] > MAX_BODY_BYTES) {
                        DataBufferUtils.release(buffer);
                        sink.error(tooLarge());
                    } else {
                        sink.next(buffer);
                    }
                });
            }
        };
        return chain.filter(exchange.mutate().request(counted).build());
    }

    private static ResponseStatusException tooLarge() {
        return new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, REASON);
    }

    @Override
    public int getOrder() {
        return ORDER;
    }
}
