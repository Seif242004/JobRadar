package com.jobradar.starter.events;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/** Consumer-side helpers: envelope parsing and idempotency. */
@AutoConfiguration(afterName = {
        "org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration",
        "org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration"})
public class EventsAutoConfiguration {

    @Bean
    @ConditionalOnBean(JsonMapper.class)
    @ConditionalOnMissingBean
    EventEnvelopeReader eventEnvelopeReader(JsonMapper jsonMapper) {
        return new EventEnvelopeReader(jsonMapper);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(JdbcClient.class)
    static class Idempotency {

        @Bean
        @ConditionalOnBean(JdbcClient.class)
        @ConditionalOnMissingBean
        IdempotentConsumer idempotentConsumer(JdbcClient jdbcClient) {
            return new IdempotentConsumer(jdbcClient);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springframework.kafka.config.AbstractKafkaListenerContainerFactory")
    static class KafkaListeners {

        @Bean
        static StringFriendlyListenerConverter stringFriendlyListenerConverter() {
            return new StringFriendlyListenerConverter();
        }
    }
}
