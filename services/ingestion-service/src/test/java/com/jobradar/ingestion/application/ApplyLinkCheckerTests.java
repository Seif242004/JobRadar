package com.jobradar.ingestion.application;

import static com.jobradar.ingestion.support.Postings.raw;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.PostingClosed;
import com.jobradar.ingestion.application.port.ApplyLinkProbe.LinkState;
import com.jobradar.ingestion.domain.Posting;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.support.Pipeline;
import com.jobradar.ingestion.support.Sources;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ApplyLinkCheckerTests {

    private final Pipeline p = new Pipeline();
    private final Map<String, LinkState> pages = new HashMap<>();
    private final List<String> looked = new ArrayList<>();
    private final ConnectorRegistry connectors = new ConnectorRegistry(
            List.of(new FakeConnector("jsearch", false), new FakeConnector("lever", true)));
    private final ApplyLinkChecker checker = new ApplyLinkChecker(p.postings, url -> {
        looked.add(url.toString());
        return pages.getOrDefault(url.toString(), LinkState.OPEN);
    }, connectors, p.closer, p.clock, 10, Duration.ofDays(3), Duration.ofHours(6), 2);

    private final SourceDefinition search = Sources.of("jsearch:egypt", "jsearch", Map.of());
    private final SourceDefinition board = Sources.board("lever", "bosta", "Bosta");

    private Posting found(String source, String id, String url) {
        p.ingestion.ingest(source.equals("lever") ? board : search,
                List.of(raw(source, id, "Acme " + id, "Engineer " + id, url)));
        return p.postings.findBySourceAndExternalId(source, id).orElseThrow();
    }

    @Test
    void aPageThatSaysClosedOnTwoChecksHidesTheJob() {
        Posting job = found("jsearch", "1", "https://acme.example/jobs/1");
        pages.put("https://acme.example/jobs/1", LinkState.GONE);

        assertThat(checker.checkBatch()).isZero();
        assertThat(p.postings.linkMisses(job.id())).isEqualTo(1);

        // Not looked at again before the retry wait.
        p.clock.advance(Duration.ofHours(1));
        checker.checkBatch();
        assertThat(looked).hasSize(1);

        p.clock.advance(Duration.ofHours(6));
        assertThat(checker.checkBatch()).isOne();
        PostingClosed closed = p.events.of(PostingClosed.class).getFirst();
        assertThat(closed.postingId()).isEqualTo(job.id());
        assertThat(closed.reason()).isEqualTo(PostingCloser.LINK_CLOSED);
        assertThat(p.postings.get(job.id()).open()).isFalse();
    }

    @Test
    void anOpenPageInBetweenResetsTheCount() {
        Posting job = found("jsearch", "1", "https://acme.example/jobs/1");
        pages.put("https://acme.example/jobs/1", LinkState.GONE);
        checker.checkBatch();

        pages.put("https://acme.example/jobs/1", LinkState.OPEN);
        p.clock.advance(Duration.ofHours(7));
        checker.checkBatch();
        assertThat(p.postings.linkMisses(job.id())).isZero();

        pages.put("https://acme.example/jobs/1", LinkState.GONE);
        p.clock.advance(Duration.ofDays(4));
        checker.checkBatch();
        assertThat(p.events.of(PostingClosed.class)).isEmpty();
    }

    @Test
    void aPageThatCannotBeReadChangesNothing() {
        Posting job = found("jsearch", "1", "https://acme.example/jobs/1");
        pages.put("https://acme.example/jobs/1", LinkState.GONE);
        checker.checkBatch();
        pages.put("https://acme.example/jobs/1", LinkState.UNKNOWN);
        p.clock.advance(Duration.ofHours(7));
        checker.checkBatch();

        assertThat(p.postings.linkMisses(job.id())).isOne();
        assertThat(p.events.of(PostingClosed.class)).isEmpty();
    }

    @Test
    void companyBoardsAndBrokenLinksAreLeftToOtherChecks() {
        found("lever", "bosta:1", "https://jobs.lever.co/bosta/1");
        found("jsearch", "2", "mailto:jobs@acme.example");

        checker.checkBatch();

        assertThat(looked).isEmpty();
    }

    @Test
    void anOpenLinkIsLeftAloneUntilItsRecheckIsDue() {
        found("jsearch", "1", "https://acme.example/jobs/1");
        checker.checkBatch();
        p.clock.advance(Duration.ofDays(2));
        checker.checkBatch();
        assertThat(looked).hasSize(1);

        p.clock.advance(Duration.ofDays(2));
        checker.checkBatch();
        assertThat(looked).hasSize(2);
    }

    @Test
    void aProbeFailureCountsAsUnknown() {
        ApplyLinkChecker failing = new ApplyLinkChecker(p.postings, url -> {
            throw new IllegalStateException("boom");
        }, connectors, p.closer, p.clock, 10, Duration.ofDays(3), Duration.ofHours(6), 1);
        Posting job = found("jsearch", "1", "https://acme.example/jobs/1");

        assertThat(failing.checkBatch()).isZero();
        assertThat(Optional.of(p.postings.get(job.id())).map(Posting::open)).contains(true);
    }
}
