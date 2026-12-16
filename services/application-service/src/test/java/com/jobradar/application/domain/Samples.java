package com.jobradar.application.domain;

import com.jobradar.contracts.events.ApplyChannel;
import java.time.Instant;
import java.util.UUID;

/** Domain objects for tests. */
public final class Samples {

    public static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    public static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    private Samples() {}

    public static PostingFacts emailPosting() {
        return new PostingFacts(UUID.randomUUID(), "Backend Engineer", "Acme", "wuzzuf", ApplyChannel.EMAIL,
                "https://acme.example/jobs/1", "jobs@acme.example", null);
    }

    public static Application emailApplication() {
        PostingFacts posting = emailPosting();
        return Application.propose(USER, posting, UUID.randomUUID(), ApplyChannel.EMAIL, posting.applyEmail(),
                "Dear team, please find my CV attached.", ProposedBy.SYSTEM, NOW);
    }
}
