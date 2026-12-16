package com.jobradar.ingestion.api;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.JobType;
import com.jobradar.ingestion.domain.Level;
import com.jobradar.ingestion.domain.Posting;
import com.jobradar.ingestion.domain.TrustAssessment;
import com.jobradar.ingestion.domain.TrustFlag;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

final class ApiFixtures {

    static final UUID USER = UUID.fromString("0190a5b2-0000-7000-8000-000000000001");
    static final UUID POSTING = UUID.fromString("0190a5b2-0000-7000-8000-0000000000aa");

    private ApiFixtures() {}

    static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")));
    }

    static RequestPostProcessor admin() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("ADMIN")))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    static RequestPostProcessor service() {
        return jwt().jwt(j -> j.subject("matching-service").claim("scope", "internal"));
    }

    static Posting posting() {
        return posting(POSTING, new TrustAssessment(0.35, List.of(TrustFlag.PAY_TO_APPLY, TrustFlag.LOW_TRUST)));
    }

    static Posting posting(UUID id, TrustAssessment trust) {
        Instant seen = Instant.parse("2026-11-10T12:00:00Z");
        return new Posting(id, "greenhouse", "greenhouse:gitlab", "gitlab:1", UUID.randomUUID(), "GitLab",
                "Backend Engineer", "Remote", RemotePolicy.REMOTE, Level.UNKNOWN, JobType.FULL_TIME,
                "Build things.", "https://job-boards.greenhouse.io/gitlab/jobs/1", ApplyChannel.ATS, null,
                "https://job-boards.greenhouse.io/gitlab/jobs/1", "hash", seen.minusSeconds(3600), seen, seen, null,
                null, 0, null, trust, null);
    }
}
