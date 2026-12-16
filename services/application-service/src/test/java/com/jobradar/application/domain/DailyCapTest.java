package com.jobradar.application.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DailyCapTest {

    private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");

    @ParameterizedTest(name = "{0} is in the Cairo day starting {1}")
    @CsvSource({
            // December: Cairo is UTC+2, so the local day starts at 22:00 UTC the evening before.
            "2026-12-16T10:00:00Z, 2026-12-15T22:00:00Z, 2026-12-16T22:00:00Z",
            "2026-12-16T21:59:59Z, 2026-12-15T22:00:00Z, 2026-12-16T22:00:00Z",
            "2026-12-16T22:00:00Z, 2026-12-16T22:00:00Z, 2026-12-17T22:00:00Z",
            // July: Egypt's summer time, UTC+3.
            "2026-07-01T20:59:59Z, 2026-06-30T21:00:00Z, 2026-07-01T21:00:00Z",
            "2026-07-01T21:00:00Z, 2026-07-01T21:00:00Z, 2026-07-02T21:00:00Z"})
    void theDayFollowsCairoMidnightNotUtc(Instant now, Instant dayStart, Instant nextReset) {
        DailyCap cap = new DailyCap(10, CAIRO);

        assertThat(cap.dayStart(now)).isEqualTo(dayStart);
        assertThat(cap.nextReset(now)).isEqualTo(nextReset);
    }

    @Test
    void theDstSwitchDayIsShorterThan24Hours() {
        // Egypt moves clocks forward on the last Friday of April (2026-04-24): that local day has 23 hours.
        DailyCap cap = new DailyCap(10, CAIRO);
        Instant during = Instant.parse("2026-04-24T12:00:00Z");

        assertThat(java.time.Duration.between(cap.dayStart(during), cap.nextReset(during)).toHours()).isEqualTo(23);
    }

    @Test
    void allowsUpToTheLimit() {
        DailyCap cap = new DailyCap(3, CAIRO);

        assertThat(cap.allowsAnother(2)).isTrue();
        assertThat(cap.allowsAnother(3)).isFalse();
        assertThat(cap.remaining(1)).isEqualTo(2);
        assertThat(cap.remaining(7)).isZero();
    }

    @Test
    void profileValuesOutOfRangeFallBackToTheDefault() {
        assertThat(DailyCap.of(null, CAIRO).limit()).isEqualTo(DailyCap.DEFAULT_LIMIT);
        assertThat(DailyCap.of(0, CAIRO).limit()).isEqualTo(DailyCap.DEFAULT_LIMIT);
        assertThat(DailyCap.of(500, CAIRO).limit()).isEqualTo(DailyCap.DEFAULT_LIMIT);
        assertThat(DailyCap.of(4, CAIRO).limit()).isEqualTo(4);
        assertThatThrownBy(() -> new DailyCap(0, CAIRO)).isInstanceOf(IllegalArgumentException.class);
    }
}
