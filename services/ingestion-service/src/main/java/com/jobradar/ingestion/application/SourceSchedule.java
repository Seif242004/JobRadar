package com.jobradar.ingestion.application;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import org.springframework.scheduling.support.CronExpression;

/**
 * When a source may run next, from {@code source.schedule}: an ISO-8601 interval such as
 * {@code PT15M} (at most one run per interval) or a six-field Spring cron expression such as
 * {@code 0 0 6 * * *} (cron evaluated in UTC).
 */
public sealed interface SourceSchedule {

    /** The earliest time the next run may start, given the start of the previous one. */
    Instant nextAfter(Instant lastRunAt);

    record Interval(Duration every) implements SourceSchedule {
        @Override
        public Instant nextAfter(Instant lastRunAt) {
            return lastRunAt.plus(every);
        }
    }

    record Cron(CronExpression expression) implements SourceSchedule {
        @Override
        public Instant nextAfter(Instant lastRunAt) {
            ZonedDateTime next = expression.next(lastRunAt.atZone(ZoneOffset.UTC));
            return next == null ? Instant.MAX : next.toInstant();
        }
    }

    /** @throws IllegalArgumentException for text that is neither an interval nor a cron expression */
    static SourceSchedule parse(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("a source needs a schedule");
        }
        String value = text.strip();
        if (value.startsWith("P") || value.startsWith("p")) {
            try {
                Duration every = Duration.parse(value);
                if (every.isNegative() || every.isZero()) {
                    throw new IllegalArgumentException("schedule interval must be positive: " + value);
                }
                return new Interval(every);
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("not an ISO-8601 duration: " + value, e);
            }
        }
        return new Cron(CronExpression.parse(value));
    }
}
