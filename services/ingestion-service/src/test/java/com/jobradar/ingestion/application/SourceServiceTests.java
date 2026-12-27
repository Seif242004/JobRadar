package com.jobradar.ingestion.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.domain.SourceHealth;
import com.jobradar.ingestion.domain.SourceRun;
import com.jobradar.ingestion.support.InMemorySourceRunStore;
import com.jobradar.ingestion.support.InMemorySourceStore;
import com.jobradar.ingestion.support.Pipeline;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class SourceServiceTests {

    private final Pipeline p = new Pipeline();
    private final FakeConnector remotive = new FakeConnector("remotive", false);
    private final FakeConnector gmail = new FakeConnector("gmail", false);
    private final InMemorySourceStore sources = new InMemorySourceStore(
            new SourceDefinition("remotive:all", "remotive", SourceConfig.EMPTY, false, "PT6H", 2, null, null),
            new SourceDefinition("gmail:alerts", "gmail", SourceConfig.EMPTY, true, "PT5M", 60, null, null));
    private final InMemorySourceRunStore runs = new InMemorySourceRunStore();
    private final List<Runnable> queued = new ArrayList<>();
    private final ConnectorRegistry registry = new ConnectorRegistry(List.of(remotive, gmail));
    private final SourceService service = new SourceService(sources, runs, registry,
            new SourceRunner(sources, runs, registry, p.ingestion, p.closer, p.clock, p.rules, queued::add), p.clock);

    @Test
    void listsSourcesWithTheirLatestRun() {
        UUID runId = service.trigger("remotive:all");
        gmail.configured = false;

        assertThat(service.list()).extracting(v -> v.source().key()).containsExactly("gmail:alerts", "remotive:all");
        assertThat(service.list().get(0).configured()).isFalse();
        assertThat(service.list().get(1).lastRun()).extracting(SourceRun::id).isEqualTo(runId);
        assertThat(service.list().get(0).lastRun()).isNull();
    }

    @Test
    void aSourceWhoseKeyOnlyTheHourlyRefreshHoldsIsNotShownAsMissingIt() {
        service.trigger("gmail:alerts");
        queued.removeFirst().run();
        gmail.configured = false; // the website's own server has no key

        assertThat(service.view("gmail:alerts")).satisfies(v -> {
            assertThat(v.configured()).isTrue();
            assertThat(v.health()).isEqualTo(SourceHealth.OK);
        });
        assertThat(service.list().get(0).configured()).isTrue();

        p.clock.advance(Duration.ofDays(10));
        assertThat(service.view("gmail:alerts").health()).isEqualTo(SourceHealth.NEEDS_SETUP);
    }

    @Test
    void theListIsReadAgainAfterAMinuteOrAChangeMadeHere() {
        var first = service.list();
        sources.setPaused("remotive:all", true);
        assertThat(service.list()).isSameAs(first);

        p.clock.advance(Duration.ofMinutes(1));
        assertThat(service.list().get(1).paused()).isTrue();

        service.setPaused("remotive:all", false);
        assertThat(service.list().get(1).paused()).isFalse();
    }

    @Test
    void aDisabledSourceMayBeRunByHand() {
        service.trigger("remotive:all");
        queued.removeFirst().run();

        assertThat(remotive.fetched).containsExactly("remotive:all");
    }

    @Test
    void triggerRefusesUnknownUnconfiguredRunningAndBackingOffSources() {
        assertStatus(() -> service.trigger("nope"), HttpStatus.NOT_FOUND);

        gmail.configured = false;
        assertStatus(() -> service.trigger("gmail:alerts"), HttpStatus.CONFLICT);

        service.trigger("remotive:all");
        assertStatus(() -> service.trigger("remotive:all"), HttpStatus.CONFLICT);
        queued.removeFirst().run();

        sources.blockUntil("remotive:all", p.clock.instant().plus(Duration.ofMinutes(10)));
        assertStatus(() -> service.trigger("remotive:all"), HttpStatus.CONFLICT);
    }

    @Test
    void aPausedSourceIsSkippedByTheSchedulerAndShownAsPaused() {
        service.setPaused("gmail:alerts", true);

        assertThat(sources.findByKey("gmail:alerts").orElseThrow().enabled()).isFalse();
        assertThat(service.list().get(0).paused()).isTrue();
        assertThat(service.list().get(0).health()).isEqualTo(SourceHealth.PAUSED);

        service.setPaused("gmail:alerts", false);
        assertThat(service.list().get(0).health()).isEqualTo(SourceHealth.WAITING);
        assertStatus(() -> service.setPaused("nope", true), HttpStatus.NOT_FOUND);
    }

    @Test
    void runsArePagedNewestFirst() {
        for (int i = 0; i < 3; i++) {
            service.trigger("gmail:alerts");
            queued.removeFirst().run();
            p.clock.advance(Duration.ofMinutes(5));
        }

        CursorPage<SourceRun> first = service.runs("gmail:alerts", null, 2);
        CursorPage<SourceRun> second = service.runs("gmail:alerts", first.nextCursor(), 2);

        assertThat(first.items()).hasSize(2);
        assertThat(first.items().get(0).startedAt()).isAfter(first.items().get(1).startedAt());
        assertThat(second.items()).hasSize(1);
        assertThat(second.nextCursor()).isNull();
        assertStatus(() -> service.runs("nope", null, 2), HttpStatus.NOT_FOUND);
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(status));
    }

}
