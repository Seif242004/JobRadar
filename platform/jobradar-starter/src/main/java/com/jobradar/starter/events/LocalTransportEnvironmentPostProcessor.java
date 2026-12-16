package com.jobradar.starter.events;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.util.StringUtils;

/**
 * With {@code jobradar.events.transport=local}, switches Spring Modulith's Kafka externalizer off so the
 * outbox has exactly one transport ({@link LocalTransportAutoConfiguration}'s). Any exclusions the
 * service already lists are kept.
 */
public class LocalTransportEnvironmentPostProcessor implements EnvironmentPostProcessor {

    static final String KAFKA_EXTERNALIZER =
            "org.springframework.modulith.events.kafka.KafkaEventExternalizerConfiguration";
    private static final String EXCLUDE = "spring.autoconfigure.exclude";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!"local".equals(environment.getProperty(LocalTransportAutoConfiguration.TRANSPORT))) {
            return;
        }
        Set<String> excluded = new LinkedHashSet<>(
                StringUtils.commaDelimitedListToSet(environment.getProperty(EXCLUDE, "")));
        excluded.removeIf(String::isBlank);
        excluded.add(KAFKA_EXTERNALIZER);
        environment.getPropertySources().addFirst(new MapPropertySource("jobradar-local-transport",
                Map.of(EXCLUDE, String.join(",", excluded))));
    }
}
