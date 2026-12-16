package com.jobradar.gateway.routing;

import com.jobradar.gateway.config.GatewayProperties;
import java.net.URI;
import java.util.Objects;
import java.util.function.Function;

/** The services the gateway routes to, each resolved to its configured base URI. */
public enum Backend {
    IDENTITY(GatewayProperties.Services::identity),
    PROFILE(GatewayProperties.Services::profile),
    INGESTION(GatewayProperties.Services::ingestion),
    MATCHING(GatewayProperties.Services::matching),
    TAILORING(GatewayProperties.Services::tailoring),
    APPLICATION(GatewayProperties.Services::application),
    NOTIFICATION(GatewayProperties.Services::notification),
    LLM_GATEWAY(GatewayProperties.Services::llmGateway),
    AGENT(GatewayProperties.Services::agent);

    private final Function<GatewayProperties.Services, URI> uri;

    Backend(Function<GatewayProperties.Services, URI> uri) {
        this.uri = uri;
    }

    public URI uri(GatewayProperties.Services services) {
        return Objects.requireNonNull(uri.apply(services), () -> "no URI configured for " + this);
    }
}
