package com.jobradar.starter.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.starter.JobRadarProperties;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.modulith.events.EventExternalizationConfiguration;
import org.springframework.modulith.events.RoutingTarget;

/**
 * Transactional outbox: a service publishes a {@link DomainEvent} with Spring's
 * {@code ApplicationEventPublisher} inside its transaction. Spring Modulith stores the publication in
 * the same database transaction ({@code event_publication} table) and, after commit, this
 * configuration wraps it in an {@link EventEnvelope} and sends it to the event's own topic and key.
 * If Kafka is down, the publication stays incomplete and is resubmitted later, so the state change
 * and the event can never disagree (docs/v2/adr/0003-kafka-with-modulith-outbox.md).
 */
@AutoConfiguration
@ConditionalOnClass(EventExternalizationConfiguration.class)
@EnableConfigurationProperties(JobRadarProperties.class)
public class OutboxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    EventExternalizationConfiguration jobRadarEventExternalization(JobRadarProperties properties) {
        String source = properties.service();
        return EventExternalizationConfiguration.externalizing()
                .select(event -> event instanceof DomainEvent)
                .route(DomainEvent.class, event -> RoutingTarget.forTarget(event.topic()).andKey(event.key()))
                .mapping(DomainEvent.class, event -> EventEnvelope.of(event, source))
                .build();
    }
}
