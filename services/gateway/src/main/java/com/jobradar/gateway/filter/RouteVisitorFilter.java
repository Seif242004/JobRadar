package com.jobradar.gateway.filter;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Gives calls that came through our own Cloudflare Worker (deploy/cloudflare) their visitor's address back.
 * They all arrive from Cloudflare, so without it every visitor shares one address, and with it one sign-in
 * limit. The Worker names the visitor in a header and proves itself with a key that only it and this server
 * know; the address then replaces {@code X-Forwarded-For}, which the limits here and in identity-service read.
 *
 * <p>Both headers are dropped from every request, so a client can't name an address by itself, and the key
 * travels no further. Without a configured key nothing else happens.
 */
@Component
public class RouteVisitorFilter implements WebFilter, Ordered {

    public static final String VISITOR = "X-JobRadar-Visitor";
    public static final String KEY = "X-JobRadar-Route-Key";
    /** Before anything reads the client's address. */
    public static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 1;

    private static final String X_FORWARDED_FOR = "X-Forwarded-For";
    private static final Pattern ADDRESS = Pattern.compile("[0-9a-f.:]{2,45}");
    private static final int SHORTEST_KEY = 24;
    private static final Logger log = LoggerFactory.getLogger(RouteVisitorFilter.class);

    private final byte[] key;

    public RouteVisitorFilter(@Value("${jobradar.gateway.route-key:}") String key) {
        String trimmed = key == null ? "" : key.trim();
        if (!trimmed.isEmpty() && trimmed.length() < SHORTEST_KEY) {
            log.warn("The Cloudflare route key is shorter than {} characters and is not used", SHORTEST_KEY);
            trimmed = "";
        }
        this.key = trimmed.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String visitor = exchange.getRequest().getHeaders().getFirst(VISITOR);
        String shown = exchange.getRequest().getHeaders().getFirst(KEY);
        if (visitor == null && shown == null) {
            return chain.filter(exchange);
        }
        boolean believed = isOurs(shown) && visitor != null && ADDRESS.matcher(visitor).matches();
        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove(VISITOR);
                    headers.remove(KEY);
                    if (believed) {
                        headers.set(X_FORWARDED_FOR, visitor);
                    }
                })
                .build();
        return chain.filter(exchange.mutate().request(request).build());
    }

    private boolean isOurs(String shown) {
        // Takes the same time however much of the key is right.
        return key.length > 0 && shown != null
                && MessageDigest.isEqual(key, shown.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public int getOrder() {
        return ORDER;
    }
}
