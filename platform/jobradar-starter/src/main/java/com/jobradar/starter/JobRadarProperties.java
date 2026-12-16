package com.jobradar.starter;

import java.net.URI;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings every JobRadar service shares, under the {@code jobradar} prefix.
 *
 * @param service  this service's name; used as the event source and in logs
 * @param security how incoming requests are authenticated
 * @param internal how this service authenticates to other services for background work
 */
@ConfigurationProperties("jobradar")
public record JobRadarProperties(String service, Security security, Internal internal) {

    public JobRadarProperties {
        service = service == null || service.isBlank() ? "jobradar-service" : service;
        security = security == null ? new Security(null, null, List.of(), true) : security;
        internal = internal == null ? new Internal(null, null, null) : internal;
    }

    /**
     * @param jwksUri     identity-service JWKS endpoint used to verify access tokens
     * @param issuer      expected {@code iss} claim; checked when set
     * @param publicPaths Ant-style paths that need no token (actuator health and API docs are always public)
     * @param enabled     false turns the shared filter chain off, for a service that defines its own
     */
    public record Security(URI jwksUri, String issuer, List<String> publicPaths, boolean enabled) {
        public Security {
            publicPaths = publicPaths == null ? List.of() : List.copyOf(publicPaths);
        }
    }

    /**
     * @param tokenUri     identity-service client-credentials endpoint
     * @param clientId     this service's client id
     * @param clientSecret this service's client secret (from the environment, never committed)
     */
    public record Internal(URI tokenUri, String clientId, String clientSecret) {
        public boolean configured() {
            return tokenUri != null && clientId != null && !clientId.isBlank()
                    && clientSecret != null && !clientSecret.isBlank();
        }
    }
}
