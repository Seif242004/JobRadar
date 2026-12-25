package com.jobradar.starter.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.modulith.events.EventExternalizationConfiguration;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.EnableAsync;
import tools.jackson.databind.json.JsonMapper;

class LocalTransportAutoConfigurationTest {

    private final ApplicationContextRunner contexts = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(LocalTransportAutoConfiguration.class,
                    TaskExecutionAutoConfiguration.class))
            .withUserConfiguration(App.class)
            .withPropertyValues("jobradar.events.transport=local", "spring.threads.virtual.enabled=true");

    /** Boot brings its own @Async set-up, and with two of them every event stays in the outbox. */
    @Test
    void eventsAreHandedOverOnThePublisherThreads() {
        contexts.run(context -> assertThat(context.getBean(Work.class).threadName())
                .succeedsWithin(5, TimeUnit.SECONDS)
                .asString().startsWith("local-publish-"));
    }

    static class Work {
        @Async
        public CompletableFuture<String> threadName() {
            return CompletableFuture.completedFuture(Thread.currentThread().getName());
        }
    }

    @Configuration
    @EnableAsync(proxyTargetClass = true)
    static class App {
        @Bean
        Work work() {
            return new Work();
        }

        @Bean
        EventExternalizationConfiguration externalization() {
            return EventExternalizationConfiguration.disabled();
        }

        @Bean
        JsonMapper jsonMapper() {
            return JsonMapper.builder().build();
        }
    }
}
