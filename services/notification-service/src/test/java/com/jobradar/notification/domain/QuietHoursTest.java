package com.jobradar.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class QuietHoursTest {

    static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");
    final QuietHours night = new QuietHours(LocalTime.of(23, 0), LocalTime.of(7, 30));

    @Test
    void aWindowMayWrapPastMidnight() {
        assertThat(night.contains(LocalTime.of(23, 0))).isTrue();
        assertThat(night.contains(LocalTime.of(2, 0))).isTrue();
        assertThat(night.contains(LocalTime.of(7, 29))).isTrue();
        assertThat(night.contains(LocalTime.of(7, 30))).isFalse();
        assertThat(night.contains(LocalTime.of(12, 0))).isFalse();
    }

    @Test
    void aDaytimeWindowDoesNotWrap() {
        QuietHours lunch = new QuietHours(LocalTime.of(12, 0), LocalTime.of(13, 0));
        assertThat(lunch.contains(LocalTime.of(12, 30))).isTrue();
        assertThat(lunch.contains(LocalTime.of(13, 0))).isFalse();
        assertThat(lunch.contains(LocalTime.of(11, 59))).isFalse();
    }

    @Test
    void lateEveningEndsTomorrowMorningInTheUsersZone() {
        // 21:30 UTC is 23:30 in Cairo (UTC+2 in December).
        assertThat(night.endOfWindowContaining(Instant.parse("2026-12-16T21:30:00Z"), CAIRO))
                .contains(Instant.parse("2026-12-17T05:30:00Z"));
    }

    @Test
    void earlyMorningEndsTheSameDay() {
        assertThat(night.endOfWindowContaining(Instant.parse("2026-12-17T01:00:00Z"), CAIRO))
                .contains(Instant.parse("2026-12-17T05:30:00Z"));
    }

    @Test
    void outsideTheWindowNothingIsHeld() {
        assertThat(night.endOfWindowContaining(Instant.parse("2026-12-16T10:00:00Z"), CAIRO)).isEmpty();
    }

    @Test
    void anEmptyWindowIsRefused() {
        assertThatThrownBy(() -> new QuietHours(LocalTime.NOON, LocalTime.NOON))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
