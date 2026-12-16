package com.jobradar.ingestion.config;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.events.PostingIngested;
import com.jobradar.starter.JobRadarProperties;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.modulith.events.EventExternalizationConfiguration;
import org.springframework.modulith.events.RoutingTarget;

/**
 * The starter's externalization (DomainEvent → its topic and key, wrapped in an EventEnvelope),
 * plus the {@code freshness} Kafka header on {@code posting.ingested} (docs/v2/03-services.md), so
 * matching can route hot postings to its fast lane without parsing the value. The starter backs off
 * when this bean exists.
 */
@Configuration(proxyBeanMethods = false)
class EventHeadersConfiguration {

    static final String FRESHNESS_HEADER = "freshness";

    @Bean
    EventExternalizationConfiguration jobRadarEventExternalization(JobRadarProperties properties) {
        String source = properties.service();
        return EventExternalizationConfiguration.externalizing()
                .select(event -> event instanceof DomainEvent)
                .route(DomainEvent.class, event -> RoutingTarget.forTarget(event.topic()).andKey(event.key()))
                .mapping(DomainEvent.class, event -> EventEnvelope.of(event, source))
                .headers(EventHeadersConfiguration::headers)
                .build();
    }

    /** Works on the event before or after mapping, whichever Modulith hands in. */
    static Map<String, Object> headers(Object event) {
        Object data = event instanceof EventEnvelope<?> envelope ? envelope.data() : event;
        if (data instanceof PostingIngested ingested && ingested.freshness() != null) {
            // byte[] so the Kafka header mapper passes it through raw instead of as a JSON string.
            return Map.of(FRESHNESS_HEADER,
                    ingested.freshness().name().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
        }
        return Map.of();
    }
}
