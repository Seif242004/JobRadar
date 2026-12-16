package com.jobradar.agent.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where the services the agent calls live, and how long to wait for them ({@code jobradar.agent.clients}).
 * Model calls get a longer read timeout: the gateway may fall back across providers within one call.
 */
@ConfigurationProperties("jobradar.agent.clients")
public record ServiceClientsProperties(String llmGateway, String profile, String ingestion, String matching,
        String tailoring, String application, Duration connectTimeout, Duration readTimeout,
        Duration llmReadTimeout) {

    public ServiceClientsProperties {
        llmGateway = orDefault(llmGateway, "http://localhost:8088");
        profile = orDefault(profile, "http://localhost:8082");
        ingestion = orDefault(ingestion, "http://localhost:8083");
        matching = orDefault(matching, "http://localhost:8084");
        tailoring = orDefault(tailoring, "http://localhost:8085");
        application = orDefault(application, "http://localhost:8086");
        connectTimeout = connectTimeout == null ? Duration.ofSeconds(3) : connectTimeout;
        readTimeout = readTimeout == null ? Duration.ofSeconds(15) : readTimeout;
        llmReadTimeout = llmReadTimeout == null ? Duration.ofSeconds(120) : llmReadTimeout;
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
