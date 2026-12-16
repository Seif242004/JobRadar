package com.jobradar.notification.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;

/**
 * The daily digest goes out once per local day, at the user's digest time (08:00 by default) in their
 * own time zone. If the service was down at that moment the digest still goes out later the same
 * day; it is never sent twice for a day ({@code digest_run} has the day in its primary key).
 */
public final class DigestSchedule {

    private DigestSchedule() {}

    /** The local day whose digest is due now, or empty when it is too early or already done. */
    public static Optional<LocalDate> dueDay(Instant now, ZoneId zone, LocalTime digestTime, Optional<LocalDate> lastRun) {
        ZonedDateTime local = now.atZone(zone);
        if (local.toLocalTime().isBefore(digestTime)) {
            return Optional.empty();
        }
        LocalDate today = local.toLocalDate();
        if (lastRun.isPresent() && !lastRun.get().isBefore(today)) {
            return Optional.empty();
        }
        return Optional.of(today);
    }
}
