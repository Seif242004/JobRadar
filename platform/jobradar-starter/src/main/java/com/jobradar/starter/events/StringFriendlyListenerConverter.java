package com.jobradar.starter.events;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.kafka.config.AbstractKafkaListenerContainerFactory;
import org.springframework.kafka.support.converter.MessagingMessageConverter;

/**
 * spring-modulith-events-kafka registers a JSON message converter that Boot then applies to every
 * listener container factory. Our listeners receive the raw envelope JSON as a {@code String} (or a
 * {@code ConsumerRecord<String, String>}) and parse it with {@link EventEnvelopeReader}, so the
 * JSON converter only gets in the way: it tries to convert the payload and fails before the
 * listener runs. Listener factories get the plain messaging converter back.
 */
class StringFriendlyListenerConverter implements BeanPostProcessor {

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof AbstractKafkaListenerContainerFactory<?, ?, ?> factory) {
            factory.setRecordMessageConverter(new MessagingMessageConverter());
        }
        return bean;
    }
}
