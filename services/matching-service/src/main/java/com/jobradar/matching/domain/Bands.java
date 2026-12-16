package com.jobradar.matching.domain;

import com.jobradar.contracts.events.Band;
import java.time.Duration;
import java.time.Instant;

/**
 * Band and priority rules ("freshness first", ported unchanged from v1).
 *
 * <p>Both are functions of the clock, so they are never stored: a match is classified when it is read,
 * and lists are always current. {@link #rankKey} gives SQL a sort key that does not depend on the clock
 * but orders matches exactly as priority does.
 */
public final class Bands {

    public static final Duration HOT_WINDOW = Duration.ofHours(2);
    public static final Duration WARM_WINDOW = Duration.ofDays(7);
    public static final double HOT_MIN_FIT = 80.0;
    public static final double HALF_LIFE_HOURS = 6.0;

    /** A match without a fit score ranks as if its fit were this small: by age alone, below scored ones. */
    static final double RANK_FIT_FLOOR = 0.01;

    private Bands() {}

    /** Age = now minus the earlier of {@code postedAt} and {@code firstSeenAt}; never negative. */
    public static Duration age(Instant postedAt, Instant firstSeenAt, Instant now) {
        Duration age = Duration.between(reference(postedAt, firstSeenAt), now);
        return age.isNegative() ? Duration.ZERO : age;
    }

    /** The instant age counts from: the earlier of the two dates (a source may backdate postedAt). */
    public static Instant reference(Instant postedAt, Instant firstSeenAt) {
        return postedAt != null && postedAt.isBefore(firstSeenAt) ? postedAt : firstSeenAt;
    }

    /**
     * @param fitScore 0 to 100, or null while no fit score exists (no embeddings); a null fit does not
     *                 block the hot band, so the posting is still pushed on freshness alone
     * @param deadline closing date, or null
     */
    public static Band classify(Duration age, Double fitScore, Instant deadline) {
        if (deadline != null) {
            return Band.DEADLINE;
        }
        if (age.compareTo(HOT_WINDOW) < 0 && (fitScore == null || fitScore >= HOT_MIN_FIT)) {
            return Band.HOT;
        }
        // A fresh posting with a fit below 80 is not worth an instant push; it joins the batch.
        return age.compareTo(WARM_WINDOW) < 0 ? Band.WARM : Band.BACKLOG;
    }

    /** Priority = fit x freshness, where freshness halves every 6 hours. */
    public static double priority(double fitScore, Duration age) {
        double ageHours = age.toMillis() / 3_600_000.0;
        return fitScore * Math.pow(0.5, ageHours / HALF_LIFE_HOURS);
    }

    /**
     * A clock-free sort key with the same order as {@link #priority}.
     *
     * <p>log2(priority) = log2(fit) - (now - reference) / 6h. The {@code now} term is the same for every
     * match, so dropping it keeps the order: key = log2(fit) + reference / 6h. Stored at scoring time,
     * it lets the database sort and paginate by priority even though priority itself keeps decaying.
     */
    public static double rankKey(Double fitScore, Instant reference) {
        double fit = fitScore == null ? RANK_FIT_FLOOR : Math.max(RANK_FIT_FLOOR, fitScore);
        double referenceHours = reference.toEpochMilli() / 3_600_000.0;
        return Math.log(fit) / Math.log(2) + referenceHours / HALF_LIFE_HOURS;
    }
}
