package com.jobradar.ingestion.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.domain.SourceRun;
import com.jobradar.ingestion.domain.RunStatus;
import com.jobradar.ingestion.support.InMemorySourceRunStore;
import com.jobradar.ingestion.support.InMemorySourceStore;
import com.jobradar.ingestion.support.Pipeline;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SourceSchedulerTests {

    private final Pipeline p = new Pipeline();
    private final FakeConnector remotive = new FakeConnector("remotive", false);
    private final FakeConnector gmail = new FakeConnector("gmail", false);
    private final InMemorySourceRunStore runs = new InMemorySourceRunStore();

    private SourceScheduler scheduler(InMemorySourceStore sources) {
        ConnectorRegistry registry = new ConnectorRegistry(List.of(remotive, gmail));
        SourceRunner runner = new SourceRunner(sources, runs, registry, p.ingestion, p.closer, p.clock, p.rules, Runnable::run);
        return new SourceScheduler(sources, runs, registry, runner, p.closer, p.clock);
    }

    private static SourceDefinition source(String key, String type, boolean enabled, String schedule, Map<String, Object> config) {
        return new SourceDefinition(key, type, new SourceConfig(config), enabled, schedule, 0, null, null);
    }

    @Test
    void eachEnabledSourceRunsOnItsOwnSchedule() {
        InMemorySourceStore sources = new InMemorySourceStore(
                source("remotive:all", "remotive", true, "PT6H", Map.of()),
                source("gmail:alerts", "gmail", true, "PT5M", Map.of()));
        SourceScheduler scheduler = scheduler(sources);

        scheduler.tick();
        p.clock.advance(Duration.ofMinutes(5));
        scheduler.tick();
        p.clock.advance(Duration.ofMinutes(1));
        scheduler.tick();

        assertThat(remotive.fetched).hasSize(1);
        assertThat(gmail.fetched).hasSize(2);
    }

    @Test
    void disabledAndUnconfiguredSourcesAreSkipped() {
        gmail.configured = false;
        InMemorySourceStore sources = new InMemorySourceStore(
                source("remotive:all", "remotive", false, "PT6H", Map.of()),
                source("gmail:alerts", "gmail", true, "PT5M", Map.of()),
                source("unknown:x", "no-such-type", true, "PT5M", Map.of()));

        scheduler(sources).tick();

        assertThat(remotive.fetched).isEmpty();
        assertThat(gmail.fetched).isEmpty();
        assertThat(runs.all()).isEmpty();
    }

    @Test
    void theDailyCapCountsRecentRuns() {
        InMemorySourceStore sources = new InMemorySourceStore(
                source("remotive:all", "remotive", true, "PT1M", Map.of("maxRunsPerDay", 2)));
        SourceScheduler scheduler = scheduler(sources);

        for (int i = 0; i < 5; i++) {
            scheduler.tick();
            p.clock.advance(Duration.ofMinutes(10));
        }

        assertThat(remotive.fetched).hasSize(2);
    }

    @Test
    void aBrokenScheduleDoesNotStopOtherSources() {
        InMemorySourceStore sources = new InMemorySourceStore(
                source("bad:x", "remotive", true, "whenever", Map.of()),
                source("gmail:alerts", "gmail", true, "PT5M", Map.of()));
        runs.add(new SourceRun(UUID.randomUUID(), "other", p.clock.instant(), null, RunStatus.SUCCEEDED, 0, 0, 0, 0, null));

        scheduler(sources).tick();

        assertThat(gmail.fetched).containsExactly("gmail:alerts");
    }
}
