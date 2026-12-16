package com.jobradar.starter;

import java.io.IOException;
import java.io.UncheckedIOException;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.PropertiesPropertySourceLoader;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * Adds {@code jobradar-defaults.properties} as the lowest-precedence property source, so every service
 * starts with the same production habits (virtual threads, graceful shutdown, health probes, JSON
 * logs, tracing) and can still override any of them in its own {@code application.yml}.
 */
public class DefaultsEnvironmentPostProcessor implements EnvironmentPostProcessor {

    private static final String NAME = "jobradar-defaults";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        try {
            for (PropertySource<?> source : new PropertiesPropertySourceLoader()
                    .load(NAME, new ClassPathResource(NAME + ".properties"))) {
                environment.getPropertySources().addLast(source);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
