package com.jobradar.gateway.routing;

import com.jobradar.gateway.config.GatewayProperties;
import com.jobradar.gateway.ratelimit.RateLimitConfig.RateLimiters;
import java.net.ConnectException;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.GatewayFilterSpec;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

/**
 * Turns {@link RouteTable} into Spring Cloud Gateway routes: path rewrite, rate limit, and a retry of
 * idempotent GETs when the service cannot be reached at all (a restarting container on the VM).
 * Only connection failures are retried, never answers, so a request is never run twice and a
 * stream that has started is never replayed.
 */
@Configuration(proxyBeanMethods = false)
public class GatewayRoutes {

    @Bean
    RouteLocator jobRadarRoutes(RouteLocatorBuilder builder, GatewayProperties properties, RateLimiters limiters,
            @Qualifier("userOrIpKeyResolver") KeyResolver userOrIp, @Qualifier("ipKeyResolver") KeyResolver ip) {
        RouteLocatorBuilder.Builder routes = builder.routes();
        List<ServiceRoute> table = RouteTable.ROUTES;
        for (int i = 0; i < table.size(); i++) {
            ServiceRoute route = table.get(i);
            int order = i;
            String uri = route.backend().uri(properties.services()).toString();
            routes.route(route.id(), spec -> spec.order(order)
                    .path(route.pathPatterns())
                    .filters(filters -> filters(filters, route, limiters, userOrIp, ip))
                    .uri(uri));
        }
        return routes.build();
    }

    private static GatewayFilterSpec filters(GatewayFilterSpec filters, ServiceRoute route, RateLimiters limiters,
            KeyResolver userOrIp, KeyResolver ip) {
        boolean open = route.access() == ServiceRoute.Access.PUBLIC;
        if (route.exact()) {
            filters.setPath(route.servicePath());
        } else {
            filters.rewritePath(route.rewriteRegex(), route.rewriteReplacement());
        }
        if (open) {
            // The gateway does not check tokens on public routes, so it does not pass them on either:
            // a stale token must not turn the refresh call that replaces it into a 401.
            filters.removeRequestHeader(HttpHeaders.AUTHORIZATION);
        }
        return filters
                .requestRateLimiter(config -> config
                        .setRateLimiter(open ? limiters.auth() : limiters.user())
                        .setKeyResolver(open ? ip : userOrIp)
                        .setStatusCode(HttpStatus.TOO_MANY_REQUESTS))
                .retry(retry -> retry
                        .setRetries(2)
                        .setMethods(HttpMethod.GET)
                        .setSeries()
                        .setStatuses()
                        .setExceptions(ConnectException.class)
                        .setBackoff(Duration.ofMillis(200), Duration.ofSeconds(1), 2));
    }
}
