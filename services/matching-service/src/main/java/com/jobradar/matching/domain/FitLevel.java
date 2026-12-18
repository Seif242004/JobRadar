package com.jobradar.matching.domain;

/**
 * How well a posting fits the user, as job sites label it ("Top match", "Good match"): a function of
 * the fit score alone. How new the posting is stays a separate fact (its age), so an old posting that
 * fits well is still a top match and a brand-new one that fits poorly is not.
 *
 * <p>The thresholds live here and nowhere else; the SQL filters in the match store read them too.
 */
public enum FitLevel {
    TOP,
    GOOD,
    POSSIBLE;

    /** A fit of this much or more is a top match. */
    public static final double TOP_MIN_FIT = 75.0;
    /** A fit of this much or more (and below {@link #TOP_MIN_FIT}) is a good match. */
    public static final double GOOD_MIN_FIT = 55.0;

    /** @param fitScore 0 to 100, or null while no fit score exists; an unscored match is only possible */
    public static FitLevel of(Double fitScore) {
        if (fitScore == null) {
            return POSSIBLE;
        }
        if (fitScore >= TOP_MIN_FIT) {
            return TOP;
        }
        return fitScore >= GOOD_MIN_FIT ? GOOD : POSSIBLE;
    }
}
