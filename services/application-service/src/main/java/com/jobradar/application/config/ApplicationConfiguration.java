package com.jobradar.application.config;

import com.jobradar.application.application.ApplicationSettings;
import com.jobradar.application.domain.GhostPolicy;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Wires the pure domain rules and the clock that all business time comes from. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties({ApplicationSettings.class, SenderProperties.class, GoogleProperties.class,
        ClientsProperties.class})
public class ApplicationConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    GhostPolicy ghostPolicy(ApplicationSettings settings) {
        return new GhostPolicy(settings.ghostAfter());
    }
}
