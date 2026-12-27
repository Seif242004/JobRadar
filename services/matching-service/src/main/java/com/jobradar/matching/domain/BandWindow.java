package com.jobradar.matching.domain;

import java.time.Instant;

/**
 * The band rules as instants, for stores that filter in SQL: a posting is hot when its reference time
 * is after {@code hotSince} (and its fit is null or at least {@code hotMinFit}), warm when after
 * {@code warmSince}. Computed from {@link Bands} so the numbers live in one place.
 */
public record BandWindow(Instant hotSince, Instant warmSince, double hotMinFit) {

    public static BandWindow at(Instant now) {
        return new BandWindow(now.minus(Bands.HOT_WINDOW), now.minus(Bands.WARM_WINDOW), Bands.HOT_MIN_FIT);
    }

    /** The instant the window was made for. */
    public Instant now() {
        return hotSince.plus(Bands.HOT_WINDOW);
    }
}
