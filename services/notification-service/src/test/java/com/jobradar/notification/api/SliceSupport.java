package com.jobradar.notification.api;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** What every controller slice needs: a signed-in user. */
final class SliceSupport {

    static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    static final String EMAIL = "sara@example.com";
    static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");
    static final String PROBLEMS = "https://jobradar.dev/problems/";

    private SliceSupport() {}

    static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("email", EMAIL).claim("roles", List.of("USER")));
    }
}
