package com.jobradar.profile.api;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.jobradar.profile.application.view.BulletView;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** What every controller slice needs: a signed-in user, a calling service, and sample views. */
final class SliceSupport {

    static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");
    static final String PROBLEMS = "https://jobradar.dev/problems/";

    private SliceSupport() {}

    static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")));
    }

    static RequestPostProcessor service() {
        return jwt().jwt(j -> j.subject("agent-service").claim("scope", "internal"));
    }

    static BulletView bullet(UUID id, BulletStatus status, BulletSource source) {
        return new BulletView(id, BulletSection.EXPERIENCE, "Acme — Backend Intern",
                "Built 15+ REST services with Spring Boot.", List.of("spring-boot"), List.of("Spring Boot"),
                List.of("15+"), 3, 0, status, source, NOW);
    }
}
