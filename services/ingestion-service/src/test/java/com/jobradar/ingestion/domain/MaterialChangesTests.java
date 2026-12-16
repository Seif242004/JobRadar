package com.jobradar.ingestion.domain;

import static com.jobradar.ingestion.support.Postings.raw;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.ingestion.support.Postings;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MaterialChangesTests {

    private static final Instant NOW = Instant.parse("2026-11-10T12:00:00Z");
    private final PostingPreparer preparer = Postings.preparer();

    private final RawPosting original = raw("greenhouse", "acme:1", "Acme", "Backend Engineer", "https://acme.com/jobs/1");
    private final Posting before = Posting.create(UUID.randomUUID(), preparer.prepare(original), "greenhouse:acme", null,
            NOW.minus(Duration.ofDays(1)), null);

    @Test
    void reReadingAnUnchangedPostingIsNotAChange() {
        Posting after = before.refreshedWith(preparer.prepare(original), null, null, NOW);

        assertThat(MaterialChanges.between(before, after)).isEmpty();
    }

    @Test
    void aNewTitleOrDescriptionIsReportedByFieldName() {
        RawPosting edited = Postings.withTitle(original, "Senior Backend Engineer").withDescription(Postings.DESCRIPTION + " Now hybrid.");

        Posting after = before.refreshedWith(preparer.prepare(edited), null, null, NOW);

        assertThat(MaterialChanges.between(before, after)).containsExactly("title", "level", "description");
    }

    @Test
    void whitespaceAroundTheDescriptionIsNotAChange() {
        Posting after = before.refreshedWith(preparer.prepare(original.withDescription("  " + Postings.DESCRIPTION + "\n")),
                null, null, NOW);

        assertThat(MaterialChanges.between(before, after)).isEmpty();
    }

    @Test
    void closingIsAChangeButTheCloseTimeItselfIsNot() {
        Posting closed = before.withClosure(NOW, "deadline_passed");

        assertThat(MaterialChanges.between(before, closed)).containsExactly("closedAt");
        assertThat(MaterialChanges.between(closed, closed.withClosure(NOW.plusSeconds(60), "deadline_passed"))).isEmpty();
    }
}
