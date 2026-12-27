package com.jobradar.identity.config;

import com.jobradar.identity.application.SigningKeys;
import com.jobradar.starter.JobRadarProperties;
import com.jobradar.starter.security.VerifiedTokens;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * identity-service verifies the tokens it issued against its own key store. The starter's decoder
 * would fetch {@code /.well-known/jwks.json} over HTTP, which here means calling itself (and failing
 * while it starts); since the starter's bean is {@code @ConditionalOnMissingBean}, this one wins.
 *
 * <p>Expiry is checked against the service's own {@link Clock}, the same one that stamps the tokens,
 * so issuing and checking always agree on what "now" is.
 */
@Configuration(proxyBeanMethods = false)
public class LocalJwtDecoderConfig {

    @Bean
    JwtDecoder jwtDecoder(SigningKeys signingKeys, JobRadarProperties properties, Clock clock) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSource(signingKeys.jwkSource())
                .jwsAlgorithms(algorithms -> algorithms.addAll(VerifiedTokens.ALGORITHMS))
                .build();
        JwtTimestampValidator expiry = new JwtTimestampValidator();
        expiry.setClock(clock);
        List<OAuth2TokenValidator<Jwt>> checks = new ArrayList<>(List.of(expiry));
        String issuer = properties.security().issuer();
        if (issuer != null && !issuer.isBlank()) {
            checks.add(new JwtIssuerValidator(issuer));
        }
        // The given timestamp check replaces the default one, which would read the system clock.
        OAuth2TokenValidator<Jwt> validator = JwtValidators.createDefaultWithValidators(checks);
        decoder.setJwtValidator(validator);
        return new VerifiedTokens(validator, clock).before(decoder);
    }
}
