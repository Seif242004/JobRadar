package com.jobradar.application.api;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.jobradar.application.application.view.ApplicationView;
import com.jobradar.application.domain.ProposedBy;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.ApplyChannel;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** What every controller slice needs: a signed-in user and sample views. */
final class SliceSupport {

    static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");
    static final String PROBLEMS = "https://jobradar.dev/problems/";
    static final String JWKS = "jobradar.security.jwks-uri=http://localhost:1/jwks";
    static final String PUBLIC_CALLBACK = "jobradar.security.public-paths=/applications/gmail/callback";

    private SliceSupport() {}

    static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")));
    }

    static ApplicationView email(UUID id, ApplicationStatus status) {
        return new ApplicationView(id, UUID.randomUUID(), UUID.randomUUID(), ApplyChannel.EMAIL, "jobs@acme.example",
                null, status, "Dear team,", NOW, NOW, status == ApplicationStatus.PROPOSED ? null : NOW,
                status == ApplicationStatus.SENT ? NOW : null, "Backend Engineer", "Acme", "wuzzuf", null,
                ProposedBy.SYSTEM, status == ApplicationStatus.SENT ? "SENT" : null, null,
                null, null);
    }

    static ApplicationView web(UUID id, ApplicationStatus status) {
        String url = "https://boards.greenhouse.io/acme/jobs/1";
        return new ApplicationView(id, UUID.randomUUID(), UUID.randomUUID(), ApplyChannel.ATS, url, url, status,
                null, NOW, NOW, null, null, "Platform Engineer", "Acme", "greenhouse", null, ProposedBy.USER, null,
                null, "Ask about the team", NOW);
    }
}
