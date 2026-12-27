package com.jobradar.ingestion.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.support.InMemorySourceStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.event.ContextRefreshedEvent;

class SourceSeederTests {

    /** Scheduled tasks start on this event: by then every configured source has to be in the table. */
    @Test
    void theSourcesAreStoredBeforeTheSchedulerStarts() {
        InMemorySourceStore store = new InMemorySourceStore();
        SeedSources seed = new SeedSources(List.of(
                new SourceDefinition("careers:new", "careers", new SourceConfig(Map.of()), true, "PT12H", 10, null, null)));
        List<String> atStart = new ArrayList<>();
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(SourceSeeder.class, () -> new SourceSeeder(seed, store));
            context.addApplicationListener((ApplicationListener<ContextRefreshedEvent>) event ->
                    store.findAll().forEach(source -> atStart.add(source.key())));
            context.refresh();
        }
        assertThat(atStart).containsExactly("careers:new");
    }
}
