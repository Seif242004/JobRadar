package com.jobradar.ingestion.config;

import com.jobradar.ingestion.application.ConnectorRegistry;
import com.jobradar.ingestion.application.PostingCloser;
import com.jobradar.ingestion.application.SourceRunner;
import com.jobradar.ingestion.application.SourceScheduler;
import com.jobradar.ingestion.application.port.SourceRunStore;
import com.jobradar.ingestion.application.port.SourceStore;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * The dispatcher, only where {@code jobradar.ingestion.scheduling.enabled=true}, so tests and a
 * laptop never poll real sources by accident. Admin-triggered runs work either way.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "jobradar.ingestion.scheduling.enabled", havingValue = "true")
class SchedulingConfiguration {

    @Bean
    SourceScheduler sourceScheduler(SourceStore sources, SourceRunStore runs, ConnectorRegistry connectors,
            SourceRunner runner, PostingCloser closer, Clock clock, IngestionProperties properties) {
        return new SourceScheduler(sources, runs, connectors, runner, closer, clock,
                properties.scheduling().jitter(), properties.scheduling().earlyStart());
    }
}
