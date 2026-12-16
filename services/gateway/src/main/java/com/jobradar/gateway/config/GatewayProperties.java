package com.jobradar.gateway.config;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the gateway, under {@code jobradar.gateway}.
 *
 * @param services       base URIs of the backends ({@code IDENTITY_URL}, {@code PROFILE_URL}, ...)
 * @param jwksUri        identity-service's JWKS endpoint ({@code JWKS_URI})
 * @param issuer         expected {@code iss} claim of access tokens
 * @param allowedOrigins browser origins allowed by CORS ({@code FRONTEND_ORIGIN}, comma separated)
 * @param rateLimit      token buckets for signed-in users and for the public auth endpoints
 */
@ConfigurationProperties("jobradar.gateway")
public record GatewayProperties(Services services, URI jwksUri, String issuer, List<String> allowedOrigins,
        RateLimit rateLimit) {

    public GatewayProperties {
        Objects.requireNonNull(services, "jobradar.gateway.services must be configured");
        Objects.requireNonNull(jwksUri, "jobradar.gateway.jwks-uri must be configured");
        allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
        rateLimit = Objects.requireNonNullElse(rateLimit, new RateLimit(null, null));
    }

    /** One base URI per backend service. */
    public record Services(URI identity, URI profile, URI ingestion, URI matching, URI tailoring, URI application,
            URI notification, URI llmGateway, URI agent) {}

    /**
     * @param user per signed-in user (JWT subject), or per IP for anonymous calls
     * @param auth per IP on {@code /api/auth/**}, stricter because it guards password guessing
     */
    public record RateLimit(Bucket user, Bucket auth) {
        public RateLimit {
            user = Objects.requireNonNullElse(user, new Bucket(20, 40, 1));
            auth = Objects.requireNonNullElse(auth, new Bucket(1, 30, 3));
        }
    }

    /**
     * A Redis token bucket: {@code replenishRate} tokens per second up to {@code burstCapacity}; each
     * request costs {@code requestedTokens}, which allows rates below one request per second
     * (1 token/s at 3 tokens per request is 20 requests per minute).
     */
    public record Bucket(int replenishRate, int burstCapacity, int requestedTokens) {
        public Bucket {
            if (replenishRate < 1 || burstCapacity < requestedTokens || requestedTokens < 1) {
                throw new IllegalArgumentException("invalid rate limit bucket: replenishRate=" + replenishRate
                        + " burstCapacity=" + burstCapacity + " requestedTokens=" + requestedTokens);
            }
        }
    }
}
