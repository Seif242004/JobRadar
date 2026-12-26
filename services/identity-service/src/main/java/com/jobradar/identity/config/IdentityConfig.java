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

    /** BCrypt: salted, deliberately slow, at the cost of {@code password-hash-strength}. */
    @Bean
    PasswordEncoder passwordEncoder(IdentityProperties properties) {
        return passwordEncoder(properties.passwordHashStrength());
    }

    /** Also asks for a new hash when the stored one was made at another cost, lower or higher. */
    public static PasswordEncoder passwordEncoder(int strength) {
        String current = "$%02d$".formatted(strength);
        return new BCryptPasswordEncoder(strength) {
            @Override
            protected boolean upgradeEncodingNonNull(String hash) {
                return !hash.startsWith(current, 3);
            }
        };
    }

    @Bean
    KeyCipher keyCipher(IdentityProperties properties) {
        return AesGcmKeyCipher.fromSecret(properties.keys().encryptionSecret());
    }
}
