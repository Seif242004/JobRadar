package com.jobradar.gateway.ratelimit;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import org.springframework.http.server.reactive.ServerHttpRequest;

/**
 * Works out the client's address the way Tomcat's {@code RemoteIpValve} does: start from the TCP
 * peer and, while it is a trusted proxy, step one hop back through {@code X-Forwarded-For}. A client
 * that talks to the gateway directly cannot pick its own address by sending that header.
 */
public final class ClientAddress {

    private static final String X_FORWARDED_FOR = "X-Forwarded-For";

    private final Predicate<String> trustedProxy;

    /** @param trustedProxy true for addresses of proxies in front of the gateway (Caddy, an Ingress) */
    public ClientAddress(Predicate<String> trustedProxy) {
        this.trustedProxy = trustedProxy;
    }

    public String of(ServerHttpRequest request) {
        String address = Optional.ofNullable(request.getRemoteAddress()).map(ClientAddress::host).orElse("unknown");
        if (!trustedProxy.test(address)) {
            return address;
        }
        List<String> hops = request.getHeaders().getValuesAsList(X_FORWARDED_FOR);
        for (int i = hops.size() - 1; i >= 0; i--) {
            String hop = hops.get(i).trim();
            if (hop.isEmpty()) {
                continue;
            }
            address = hop;
            if (!trustedProxy.test(hop)) {
                break;
            }
        }
        return address;
    }

    private static String host(InetSocketAddress address) {
        return address.getAddress() != null ? address.getAddress().getHostAddress() : address.getHostString();
    }
}
