package com.jobradar.starter.client;

import com.jobradar.starter.JobRadarProperties;
import java.time.Clock;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.client.RestClient;

/**
 * Every {@code RestClient} built from Spring's builder carries a bearer token (user or service), so
 * service-to-service calls are always authenticated.
 */
@AutoConfiguration(afterName = "org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration")
@ConditionalOnClass({RestClient.class, RestClientCustomizer.class, JwtAuthenticationToken.class})
@EnableConfigurationProperties(JobRadarProperties.class)
public class ServiceClientAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    ServiceTokenProvider serviceTokenProvider(JobRadarProperties properties, ObjectProvider<Clock> clock) {
        // A fresh builder, not the shared one: the shared builder runs our customizer, which needs this
        // bean, so taking it here would form a creation cycle and crash startup.
        return new ServiceTokenProvider(properties.internal(), RestClient.builder(),
                clock.getIfAvailable(Clock::systemUTC));
    }

    @Bean
    RestClientCustomizer bearerTokenRestClientCustomizer(JobRadarProperties properties,
            ObjectProvider<ServiceTokenProvider> provider) {
        // The provider is looked up on the first outgoing call, never while a builder is being made.
        return builder -> builder.requestInterceptor(new BearerTokenInterceptor(
                () -> properties.internal().configured() ? Optional.ofNullable(provider.getIfAvailable())
                        : Optional.empty()));
    }
}
