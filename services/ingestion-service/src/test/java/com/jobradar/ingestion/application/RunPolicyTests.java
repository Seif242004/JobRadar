package com.jobradar.ingestion.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class RunPolicyTests {

    private static final Instant NOW = Instant.parse("2026-11-10T12:00:00Z");

    @Test
    void aSourceThatNeverRanIsDue() {
        assertThat(RunPolicy.isDue(SourceSchedule.parse("PT15M"), null, 0, 0, null, NOW)).isTrue();
    }

    @Test
    void anIntervalSourceIsDueOnceTheIntervalHasPassed() {
        SourceSchedule every15 = SourceSchedule.parse("PT15M");

        assertThat(RunPolicy.isDue(every15, NOW.minus(Duration.ofMinutes(14)), 1, 0, null, NOW)).isFalse();
        assertThat(RunPolicy.isDue(every15, NOW.minus(Duration.ofMinutes(15)), 1, 0, null, NOW)).isTrue();
    }

    @Test
    void theDailyCapHoldsEvenWhenTheIntervalHasPassed() {
        // Remotive asks for at most four calls a day.
        SourceSchedule sixHourly = SourceSchedule.parse("PT6H");

        assertThat(RunPolicy.isDue(sixHourly, NOW.minus(Duration.ofHours(7)), 4, 4, null, NOW)).isFalse();
        assertThat(RunPolicy.isDue(sixHourly, NOW.minus(Duration.ofHours(7)), 3, 4, null, NOW)).isTrue();
    }

    @Test
    void aBackOffIsHonoured() {
        SourceSchedule hourly = SourceSchedule.parse("PT1H");

        assertThat(RunPolicy.isDue(hourly, null, 0, 0, NOW.plusSeconds(1), NOW)).isFalse();
        assertThat(RunPolicy.isDue(hourly, null, 0, 0, NOW, NOW)).isTrue();
    }

    @Test
    void aCronScheduleRunsAtItsNextFireTime() {
        // Every day at 06:00 UTC.
        SourceSchedule daily = SourceSchedule.parse("0 0 6 * * *");
        Instant ranAt = Instant.parse("2026-11-10T06:00:05Z");

        assertThat(daily.nextAfter(ranAt)).isEqualTo(Instant.parse("2026-11-11T06:00:00Z"));
        assertThat(RunPolicy.isDue(daily, ranAt, 1, 0, null, Instant.parse("2026-11-11T05:59:59Z"))).isFalse();
        assertThat(RunPolicy.isDue(daily, ranAt, 1, 0, null, Instant.parse("2026-11-11T06:00:00Z"))).isTrue();
    }

    @Test
    void badSchedulesAreRejected() {
        assertThatIllegalArgumentException().isThrownBy(() -> SourceSchedule.parse(" "));
        assertThatIllegalArgumentException().isThrownBy(() -> SourceSchedule.parse("PT0S"));
        assertThatIllegalArgumentException().isThrownBy(() -> SourceSchedule.parse("P1X"));
        assertThatIllegalArgumentException().isThrownBy(() -> SourceSchedule.parse("every hour"));
    }
}
