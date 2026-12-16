package com.jobradar.ingestion.domain;

import com.jobradar.contracts.events.Freshness;
import java.time.Duration;
import java.time.Instant;

/**
 * Freshness rule: a posting's age counts from the earlier of {@code postedAt} (when the source gives
 * it) and our own {@code firstSeenAt}, so a source that re-dates old jobs cannot make them look new.
 */
public final class PostingAge {

    /** Postings at most this old are HOT: matching scores them first and may push "apply now". */
    public static final Duration HOT_WINDOW = Duration.ofHours(2);

    private PostingAge() {}

    /** Age at {@code now}; never negative, so a source clock ahead of ours yields zero. */
    public static Duration of(Instant postedAt, Instant firstSeenAt, Instant now) {
        Instant reference = postedAt != null && postedAt.isBefore(firstSeenAt) ? postedAt : firstSeenAt;
        Duration age = Duration.between(reference, now);
        return age.isNegative() ? Duration.ZERO : age;
    }

    /** HOT when the age is at most {@link #HOT_WINDOW}, BACKLOG otherwise. */
    public static Freshness freshness(Instant postedAt, Instant firstSeenAt, Instant now) {
        return of(postedAt, firstSeenAt, now).compareTo(HOT_WINDOW) <= 0 ? Freshness.HOT : Freshness.BACKLOG;
    }
}
