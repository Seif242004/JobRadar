package com.jobradar.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SourceHealthTests {

    private static final Instant NOW = Instant.parse("2026-12-16T12:00:00Z");

    private static SourceDefinition source(boolean enabled, Instant blockedUntil) {
        return new SourceDefinition("wuzzuf:egypt-tech", "wuzzuf", SourceConfig.EMPTY, enabled, "PT3H", 4, null,
                blockedUntil);
    }

    private static SourceRun run(RunStatus status, String error) {
        return new SourceRun(UUID.randomUUID(), "wuzzuf:egypt-tech", NOW.minusSeconds(60), NOW, status, 1, 1, 0, 0,
                error);
    }

    private static SourceHealth assess(SourceDefinition s, boolean paused, boolean configured, SourceRun last) {
        return SourceHealth.assess(s, paused, configured, last, NOW);
    }

    @Test
    void switchesComeFirst() {
        assertThat(assess(source(false, null), true, true, null)).isEqualTo(SourceHealth.PAUSED);
        assertThat(assess(source(false, null), false, true, null)).isEqualTo(SourceHealth.OFF);
        assertThat(assess(source(true, null), false, false, null)).isEqualTo(SourceHealth.NEEDS_SETUP);
        assertThat(assess(source(true, null), false, true, null)).isEqualTo(SourceHealth.WAITING);
    }

    @Test
    void theLatestRunDecidesTheRest() {
        Instant later = NOW.plus(Duration.ofHours(1));
        assertThat(assess(source(true, null), false, true, run(RunStatus.SUCCEEDED, null))).isEqualTo(SourceHealth.OK);
        assertThat(assess(source(true, null), false, true, run(RunStatus.SUCCEEDED, "2 postings failed")))
                .isEqualTo(SourceHealth.PARTIAL);
        assertThat(assess(source(true, null), false, true, run(RunStatus.FAILED, "500"))).isEqualTo(SourceHealth.FAILING);
        assertThat(assess(source(true, later), false, true, run(RunStatus.RATE_LIMITED, null)))
                .isEqualTo(SourceHealth.BACKING_OFF);
        assertThat(assess(source(true, later), false, true, run(RunStatus.BLOCKED, null)))
                .isEqualTo(SourceHealth.BLOCKED_BY_SITE);
    }

    @Test
    void aBackOffThatEndedMeansItWillBeTriedAgain() {
        assertThat(assess(source(true, NOW.minusSeconds(1)), false, true, run(RunStatus.BLOCKED, null)))
                .isEqualTo(SourceHealth.WAITING);
    }
}
