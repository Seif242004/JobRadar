package com.jobradar.identity.config;

import com.jobradar.identity.application.SigningKeys;
import com.jobradar.starter.JobRadarProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * identity-service verifies the tokens it issued against its own key store. The starter's decoder
 * would fetch {@code /.well-known/jwks.json} over HTTP, which here means calling itself (and failing
 * while it starts); since the starter's bean is {@code @ConditionalOnMissingBean}, this one wins.
 */
@Configuration(proxyBeanMethods = false)
public class LocalJwtDecoderConfig {

    @Bean
    JwtDecoder jwtDecoder(SigningKeys signingKeys, JobRadarProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSource(signingKeys.jwkSource()).build();
        String issuer = properties.security().issuer();
        decoder.setJwtValidator(issuer == null || issuer.isBlank()
                ? JwtValidators.createDefault()
                : JwtValidators.createDefaultWithIssuer(issuer));
        return decoder;
    }
}
