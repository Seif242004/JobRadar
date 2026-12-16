package com.jobradar.profile.config;

import com.jobradar.profile.application.ProfileSettings;
import com.jobradar.profile.domain.validation.NoInventionValidator;
import com.jobradar.profile.domain.validation.SkillDictionary;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;

/** Wires the pure domain rules (which know nothing about Spring) into the application context. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ProfileSettings.class)
public class ProfileConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    SkillDictionary skillDictionary(@Value("${jobradar.profile.skills-file:classpath:skills/skills.txt}") Resource file) {
        try (InputStream in = file.getInputStream()) {
            List<String> lines = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
            return SkillDictionary.parse(lines);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the skills dictionary " + file, e);
        }
    }

    @Bean
    NoInventionValidator noInventionValidator(SkillDictionary dictionary, ProfileSettings settings) {
        return new NoInventionValidator(dictionary, settings.suggestionMaxLength());
    }
}
