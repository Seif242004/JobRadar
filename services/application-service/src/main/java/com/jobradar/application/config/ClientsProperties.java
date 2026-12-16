package com.jobradar.application.config;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Base URLs and timeouts of the services this one calls (docs/v2/16-internal-apis.md). */
@ConfigurationProperties("jobradar.clients")
public record ClientsProperties(URI profileService, URI ingestionService, URI tailoringService, Duration connectTimeout,
        Duration readTimeout, Duration pdfReadTimeout) {

    public ClientsProperties {
        profileService = profileService == null ? URI.create("http://localhost:8082") : profileService;
        ingestionService = ingestionService == null ? URI.create("http://localhost:8083") : ingestionService;
        tailoringService = tailoringService == null ? URI.create("http://localhost:8085") : tailoringService;
        connectTimeout = connectTimeout == null ? Duration.ofSeconds(1) : connectTimeout;
        readTimeout = readTimeout == null ? Duration.ofSeconds(5) : readTimeout;
        // A PDF may be rendered on demand; it gets more time than a JSON lookup.
        pdfReadTimeout = pdfReadTimeout == null ? Duration.ofSeconds(15) : pdfReadTimeout;
    }
}
