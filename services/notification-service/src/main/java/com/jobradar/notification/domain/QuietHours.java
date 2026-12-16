package com.jobradar.notification.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.Optional;

/**
 * A daily window in the user's local time during which nothing buzzes. The window may wrap past
 * midnight (23:00 to 07:30). The start is inclusive and the end exclusive, so a push due at exactly
 * the end time goes out.
 */
public record QuietHours(LocalTime start, LocalTime end) {

    public QuietHours {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (start.equals(end)) {
            throw new IllegalArgumentException("quiet hours must start and end at different times");
        }
    }

    public boolean wrapsMidnight() {
        return end.isBefore(start);
    }

    public boolean contains(LocalTime time) {
        return wrapsMidnight()
                ? !time.isBefore(start) || time.isBefore(end)
                : !time.isBefore(start) && time.isBefore(end);
    }

    /**
     * When the quiet window that contains {@code now} ends, or empty when {@code now} is outside it.
     * Works on local dates in the zone, so daylight-saving shifts move the end with the wall clock.
     */
    public Optional<Instant> endOfWindowContaining(Instant now, ZoneId zone) {
        ZonedDateTime local = now.atZone(zone);
        if (!contains(local.toLocalTime())) {
            return Optional.empty();
        }
        LocalDate endDay = local.toLocalDate();
        if (wrapsMidnight() && !local.toLocalTime().isBefore(start)) {
            // 23:30 inside 23:00-07:30: the window ends tomorrow morning.
            endDay = endDay.plusDays(1);
        }
        return Optional.of(ZonedDateTime.of(endDay, end, zone).toInstant());
    }
}
