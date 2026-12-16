package com.jobradar.gateway.filter;

import java.util.List;
import java.util.Locale;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Drops every incoming {@code X-User-*} header before anything else runs, so a client can never
 * claim an identity by header; services take the user from the verified JWT only.
 */
@Component
public class IdentityHeaderStrippingFilter implements WebFilter, Ordered {

    public static final String PREFIX = "x-user-";
    public static final int ORDER = Ordered.HIGHEST_PRECEDENCE;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        List<String> forged = exchange.getRequest().getHeaders().headerNames().stream()
                .filter(IdentityHeaderStrippingFilter::isIdentityHeader)
                .toList();
        if (forged.isEmpty()) {
            return chain.filter(exchange);
        }
        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(headers -> forged.forEach(headers::remove))
                .build();
        return chain.filter(exchange.mutate().request(request).build());
    }

    static boolean isIdentityHeader(String name) {
        return name.toLowerCase(Locale.ROOT).startsWith(PREFIX);
    }

    @Override
    public int getOrder() {
        return ORDER;
    }
}
