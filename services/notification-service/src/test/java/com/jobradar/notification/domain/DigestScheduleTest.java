package com.jobradar.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DigestScheduleTest {

    static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");
    static final LocalTime EIGHT = LocalTime.of(8, 0);

    @Test
    void dueAtEightInTheUsersOwnZone() {
        // 05:59 UTC is 07:59 in Cairo; 06:00 UTC is 08:00.
        assertThat(DigestSchedule.dueDay(Instant.parse("2026-12-16T05:59:00Z"), CAIRO, EIGHT, Optional.empty()))
                .isEmpty();
        assertThat(DigestSchedule.dueDay(Instant.parse("2026-12-16T06:00:00Z"), CAIRO, EIGHT, Optional.empty()))
                .contains(LocalDate.of(2026, 12, 16));
    }

    @Test
    void anotherZoneHasAnotherMorning() {
        ZoneId tokyo = ZoneId.of("Asia/Tokyo");
        // 23:00 UTC on the 15th is 08:00 on the 16th in Tokyo.
        assertThat(DigestSchedule.dueDay(Instant.parse("2026-12-15T23:00:00Z"), tokyo, EIGHT, Optional.empty()))
                .contains(LocalDate.of(2026, 12, 16));
    }

    @Test
    void onceADay() {
        Instant afternoon = Instant.parse("2026-12-16T13:00:00Z");
        assertThat(DigestSchedule.dueDay(afternoon, CAIRO, EIGHT, Optional.of(LocalDate.of(2026, 12, 16)))).isEmpty();
        assertThat(DigestSchedule.dueDay(afternoon, CAIRO, EIGHT, Optional.of(LocalDate.of(2026, 12, 15))))
                .contains(LocalDate.of(2026, 12, 16));
    }

    @Test
    void aMissedMorningIsCaughtUpLaterTheSameDay() {
        assertThat(DigestSchedule.dueDay(Instant.parse("2026-12-16T20:00:00Z"), CAIRO, EIGHT,
                Optional.of(LocalDate.of(2026, 12, 14)))).contains(LocalDate.of(2026, 12, 16));
    }
}
