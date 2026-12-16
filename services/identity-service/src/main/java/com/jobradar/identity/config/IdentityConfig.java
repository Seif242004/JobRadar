package com.jobradar.identity.config;

import com.jobradar.identity.application.port.KeyCipher;
import com.jobradar.identity.infra.crypto.AesGcmKeyCipher;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Infrastructure beans of identity-service. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IdentityProperties.class)
@EnableScheduling
public class IdentityConfig {

    /** All business time goes through this, so tests can pin it. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** BCrypt: salted, deliberately slow, and the cost can rise with hardware (cost 12 is about 250 ms). */
    @Bean
    PasswordEncoder passwordEncoder(IdentityProperties properties) {
        return new BCryptPasswordEncoder(properties.passwordHashStrength());
    }

    @Bean
    KeyCipher keyCipher(IdentityProperties properties) {
        return AesGcmKeyCipher.fromSecret(properties.keys().encryptionSecret());
    }
}
