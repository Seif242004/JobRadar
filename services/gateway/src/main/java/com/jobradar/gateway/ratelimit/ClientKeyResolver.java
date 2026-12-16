package com.jobradar.gateway.ratelimit;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Names the rate-limit bucket of a request: {@code user:<jwt subject>} for authenticated calls, so a
 * user's limit follows them across devices and networks, otherwise {@code ip:<client address>}.
 */
public final class ClientKeyResolver implements KeyResolver {

    private final ClientAddress clientAddress;
    private final boolean preferUser;

    private ClientKeyResolver(ClientAddress clientAddress, boolean preferUser) {
        this.clientAddress = clientAddress;
        this.preferUser = preferUser;
    }

    /** Per user when signed in, per IP otherwise. */
    public static ClientKeyResolver userOrIp(ClientAddress clientAddress) {
        return new ClientKeyResolver(clientAddress, true);
    }

    /** Always per IP, for the public auth endpoints where the caller is not known yet. */
    public static ClientKeyResolver ip(ClientAddress clientAddress) {
        return new ClientKeyResolver(clientAddress, false);
    }

    @Override
    public Mono<String> resolve(ServerWebExchange exchange) {
        Mono<String> byIp = Mono.fromSupplier(() -> "ip:" + clientAddress.of(exchange.getRequest()));
        if (!preferUser) {
            return byIp;
        }
        return exchange.getPrincipal()
                .filter(JwtAuthenticationToken.class::isInstance)
                .map(Authentication.class::cast)
                .map(Authentication::getName)
                .filter(subject -> !subject.isBlank())
                .map(subject -> "user:" + subject)
                .switchIfEmpty(byIp);
    }
}
