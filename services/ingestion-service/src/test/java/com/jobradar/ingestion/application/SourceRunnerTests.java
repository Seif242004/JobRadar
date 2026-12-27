package com.jobradar.ingestion.application;

import static com.jobradar.ingestion.support.Postings.raw;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.PostingClosed;
import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.application.port.SourceBlockedException;
import com.jobradar.ingestion.application.port.SourceRateLimitedException;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.RunStatus;
import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.domain.SourceRun;
import com.jobradar.ingestion.support.InMemorySourceRunStore;
import com.jobradar.ingestion.support.InMemorySourceStore;
import com.jobradar.ingestion.support.Pipeline;
import com.jobradar.ingestion.support.Postings;
import com.jobradar.ingestion.support.Sources;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SourceRunnerTests {

    private final Pipeline p = new Pipeline();
    private final SourceDefinition board = Sources.board("lever", "bosta", "Bosta");
    private final InMemorySourceStore sources = new InMemorySourceStore(board);
    private final InMemorySourceRunStore runs = new InMemorySourceRunStore();
    private final FakeConnector lever = new FakeConnector("lever", true);
    private final List<Runnable> queued = new ArrayList<>();
    private final SourceRunner runner = new SourceRunner(sources, runs, new ConnectorRegistry(List.of(lever)),
            p.ingestion, p.closer, p.clock, p.rules, queued::add);

    private SourceRun runNow() {
        UUID id = runner.start(board).orElseThrow();
        queued.removeFirst().run();
        return runs.findById(id).orElseThrow();
    }

    @Test
    void aRunFetchesIngestsAndRecordsCounts() {
        lever.answer = s -> List.of(raw("lever", "bosta:1", "Bosta", "Engineer", "https://jobs.lever.co/bosta/1"));

        SourceRun run = runNow();

        assertThat(run.status()).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(run.fetched()).isEqualTo(1);
        assertThat(run.created()).isEqualTo(1);
        assertThat(run.error()).isNull();
        assertThat(sources.leases).isEmpty();
        assertThat(sources.findByKey(board.key()).orElseThrow().lastRunAt()).isEqualTo(run.startedAt());
    }

    @Test
    void jobsPublishedLongAgoAreNotStoredWhereTheSourceSaysSo() {
        lever.answer = s -> List.of(posted("bosta:1", 10), posted("bosta:2", 400), posted("bosta:3", null));
        SourceDefinition site = new SourceDefinition(board.key(), board.type(), new SourceConfig(Map.of("boardToken", "bosta", "maxAgeDays", 90)),
                true, board.schedule(), board.rateLimitPerMinute(), null, null);

        UUID id = runner.start(site).orElseThrow();
        queued.removeFirst().run();

        SourceRun run = runs.findById(id).orElseThrow();
        assertThat(run.fetched()).isEqualTo(2);
        assertThat(run.created()).isEqualTo(2);
    }

    private RawPosting posted(String id, Integer daysAgo) {
        return new RawPosting("lever", id, "Bosta", "Engineer " + id, "Cairo", null, "Text of " + id, ApplyChannel.WEB,
                "https://jobs.lever.co/bosta/" + id, null,
                daysAgo == null ? null : p.clock.instant().minus(Duration.ofDays(daysAgo)), null);
    }

    @Test
    void onlyOneRunAtATimePerSource() {
        assertThat(runner.start(board)).isPresent();
        assertThat(runner.start(board)).isEmpty();

        queued.removeFirst().run();

        assertThat(runner.start(board)).isPresent();
    }

    @Test
    void aRateLimitedSourceBacksOff() {
        lever.answer = s -> {
            throw new SourceRateLimitedException("lever", Duration.ofMinutes(30));
        };

        SourceRun run = runNow();

        assertThat(run.status()).isEqualTo(RunStatus.RATE_LIMITED);
        assertThat(sources.findByKey(board.key()).orElseThrow().blockedUntil())
                .isEqualTo(p.clock.instant().plus(Duration.ofMinutes(30)));
        assertThat(sources.leases).isEmpty();
    }

    @Test
    void aSiteThatRefusesUsIsLeftAloneForTwelveHours() {
        lever.answer = s -> {
            throw new SourceBlockedException("lever", "human check");
        };

        SourceRun run = runNow();

        assertThat(run.status()).isEqualTo(RunStatus.BLOCKED);
        assertThat(run.error()).contains("human check").contains("not worked around");
        assertThat(sources.findByKey(board.key()).orElseThrow().blockedUntil())
                .isEqualTo(p.clock.instant().plus(Duration.ofHours(12)));
    }

    @Test
    void aFailedFetchIsRecordedAndClosesNothing() {
        lever.answer = s -> List.of(raw("lever", "bosta:1", "Bosta", "Engineer", "https://jobs.lever.co/bosta/1"));
        runNow();
        p.clock.advance(Duration.ofHours(1));
        lever.answer = s -> {
            throw new SourceFetchException("lever: board answered 500");
        };

        SourceRun first = runNow();
        p.clock.advance(Duration.ofHours(1));
        runNow();

        assertThat(first.status()).isEqualTo(RunStatus.FAILED);
        assertThat(first.error()).contains("board answered 500");
        assertThat(p.events.of(PostingClosed.class)).isEmpty();
    }

    @Test
    void aRunWithIngestErrorsDoesNotCloseMissingPostings() {
        lever.answer = s -> List.of(raw("lever", "bosta:1", "Bosta", "Engineer", "https://jobs.lever.co/bosta/1"),
                raw("lever", "bosta:2", "Bosta", "Engineer 2", "https://jobs.lever.co/bosta/2"));
        runNow();
        lever.answer = s -> List.of(Postings.withTitle(raw("lever", "bosta:3", "Bosta", "x", "https://jobs.lever.co/bosta/3"), null));
        for (int i = 0; i < 3; i++) {
            p.clock.advance(Duration.ofHours(1));
            SourceRun partial = runNow();
            assertThat(partial.status()).isEqualTo(RunStatus.SUCCEEDED);
            assertThat(partial.error()).startsWith("1 postings failed");
        }

        assertThat(p.events.of(PostingClosed.class)).isEmpty();
    }

    @Test
    void searchFeedsNeverCloseForMissingPostings() {
        FakeConnector feed = new FakeConnector("remotive", false);
        SourceDefinition remotive = Sources.of("remotive:all", "remotive", java.util.Map.of());
        InMemorySourceStore store = new InMemorySourceStore(remotive);
        SourceRunner feedRunner = new SourceRunner(store, runs, new ConnectorRegistry(List.of(feed)), p.ingestion,
                p.closer, p.clock, p.rules, Runnable::run);
        feed.answer = s -> List.of(raw("remotive", "1", "Acme", "Engineer", "https://remotive.com/1"));
        feedRunner.start(remotive);
        feed.answer = s -> List.of();
        for (int i = 0; i < 3; i++) {
            p.clock.advance(Duration.ofHours(6));
            feedRunner.start(remotive);
        }

        assertThat(p.events.of(PostingClosed.class)).isEmpty();
    }
}
