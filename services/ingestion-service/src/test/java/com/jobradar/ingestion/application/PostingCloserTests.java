package com.jobradar.ingestion.application;

import static com.jobradar.ingestion.support.Postings.raw;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.PostingClosed;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.support.Pipeline;
import com.jobradar.ingestion.support.Postings;
import com.jobradar.ingestion.support.Sources;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class PostingCloserTests {

    private final Pipeline p = new Pipeline();
    private final SourceDefinition board = Sources.board("lever", "bosta", "Bosta");

    private void run(String... ids) {
        Instant startedAt = p.clock.instant();
        p.ingestion.ingest(board, java.util.Arrays.stream(ids)
                .map(id -> raw("lever", "bosta:" + id, "Bosta", "Engineer " + id, "https://jobs.lever.co/bosta/" + id))
                .toList());
        p.closer.closeMissing(board, startedAt);
        p.clock.advance(Duration.ofHours(1));
    }

    @Test
    void aPostingMissingFromTwoConsecutiveRunsIsClosed() {
        run("1", "2");
        run("1");
        assertThat(p.events.of(PostingClosed.class)).isEmpty();

        run("1");

        PostingClosed closed = p.events.of(PostingClosed.class).getFirst();
        assertThat(closed.reason()).isEqualTo(PostingCloser.DISAPPEARED);
        assertThat(p.postings.get(closed.postingId()).externalId()).isEqualTo("bosta:2");
    }

    @Test
    void reappearingResetsTheMissCount() {
        run("1", "2");
        run("1");
        run("1", "2");
        run("1");

        assertThat(p.events.of(PostingClosed.class)).isEmpty();
    }

    @Test
    void postingsPastTheirDeadlineAreClosedOnce() {
        p.ingestion.ingest(board, List.of(Postings.withDeadline(
                raw("lever", "bosta:1", "Bosta", "Engineer", "https://jobs.lever.co/bosta/1"),
                p.clock.instant().plus(Duration.ofHours(1)))));

        assertThat(p.closer.closePastDeadline()).isZero();
        p.clock.advance(Duration.ofHours(1));
        assertThat(p.closer.closePastDeadline()).isEqualTo(1);
        assertThat(p.closer.closePastDeadline()).isZero();

        assertThat(p.events.of(PostingClosed.class)).singleElement()
                .satisfies(e -> assertThat(e.reason()).isEqualTo(IngestionService.DEADLINE_PASSED));
    }

    @Test
    void aPostingNoSourceHasSeenForThirtyDaysIsClosedAsStale() {
        p.ingestion.ingest(board, List.of(raw("lever", "bosta:1", "Bosta", "Engineer", "https://jobs.lever.co/bosta/1")));

        p.clock.advance(Duration.ofDays(29));
        assertThat(p.closer.closeStale()).isZero();
        p.clock.advance(Duration.ofDays(2));
        assertThat(p.closer.closeStale()).isEqualTo(1);
        assertThat(p.closer.closeStale()).isZero();

        assertThat(p.events.of(PostingClosed.class)).singleElement()
                .satisfies(e -> assertThat(e.reason()).isEqualTo(PostingCloser.STALE));
    }

    @Test
    void aPostingSeenAgainIsNotStale() {
        p.ingestion.ingest(board, List.of(raw("lever", "bosta:1", "Bosta", "Engineer", "https://jobs.lever.co/bosta/1")));
        p.clock.advance(Duration.ofDays(20));
        p.ingestion.ingest(board, List.of(raw("lever", "bosta:1", "Bosta", "Engineer", "https://jobs.lever.co/bosta/1")));
        p.clock.advance(Duration.ofDays(20));

        assertThat(p.closer.closeStale()).isZero();
    }
}
