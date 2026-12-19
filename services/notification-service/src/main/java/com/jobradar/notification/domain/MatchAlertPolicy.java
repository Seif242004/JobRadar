package com.jobradar.notification.domain;

import com.jobradar.contracts.events.Band;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Freshness-first alerting. Early applicants get read, so the one interrupting alert is "apply now":
 * a strong fit (default 85 or more), a posting younger than an hour, and a tailored CV ready to send.
 * Tailoring starts when matching publishes the score, so the CV usually lands seconds to minutes
 * later; a match that could become an apply-now waits up to {@code cvWaitWindow} for it (but never
 * past the hour), and then falls back to an ordinary hot push.
 *
 * <p>A match at or above the user's own threshold also gets a push when it is new to them, even if the
 * posting is a day or two old: the hourly refresh finds many postings after their first hour, and those
 * are still worth checking at once. "New to them" means matching first scored it for this user within
 * {@link #NEW_TO_USER}, so a re-score after a CV change never replays older matches. Other warm matches
 * are batched. Each posting produces at most one push.
 */
public final class MatchAlertPolicy {

    /** A strong match of a posting older than this is not pushed; it waits for the batch or digest. */
    public static final Duration STRONG_MATCH_MAX_AGE = Duration.ofHours(72);
    /** How soon after matching first scored a posting for the user a strong match still counts as new. */
    public static final Duration NEW_TO_USER = Duration.ofHours(3);

    private final Duration applyNowMaxAge;
    private final Duration cvWaitWindow;

    public MatchAlertPolicy(Duration applyNowMaxAge, Duration cvWaitWindow) {
        this.applyNowMaxAge = Objects.requireNonNull(applyNowMaxAge);
        this.cvWaitWindow = Objects.requireNonNull(cvWaitWindow);
    }

    public AlertDecision decide(AlertCandidate c, int applyNowMinFit, Instant now) {
        if (c.outcome() != null && c.outcome().pushed()) {
            return AlertDecision.NOTHING;
        }
        if (!c.scored() || !c.eligible()) {
            // A CV can arrive before its match; it waits in the candidate row for the score.
            return AlertDecision.NOTHING;
        }
        boolean strong = c.fitScore() != null && c.fitScore() >= applyNowMinFit;
        Instant freshUntil = c.postedAt().plus(applyNowMaxAge);
        boolean fresh = now.isBefore(freshUntil);
        if (strong && fresh && c.cvReady()) {
            return AlertDecision.APPLY_NOW;
        }
        if (c.band() == Band.HOT) {
            if (strong && fresh) {
                Instant waitEnd = c.firstScoredAt().plus(cvWaitWindow);
                Instant until = waitEnd.isBefore(freshUntil) ? waitEnd : freshUntil;
                if (now.isBefore(until)) {
                    return new AlertDecision.WaitForCv(until);
                }
            }
            return AlertDecision.HOT_PUSH;
        }
        if (strong && c.band() != Band.DEADLINE && isNewStrongMatch(c, now)) {
            return AlertDecision.HOT_PUSH;
        }
        if (c.band() == Band.WARM && c.outcome() == null) {
            return AlertDecision.BATCH;
        }
        return AlertDecision.NOTHING;
    }

    private static boolean isNewStrongMatch(AlertCandidate c, Instant now) {
        return now.isBefore(c.postedAt().plus(STRONG_MATCH_MAX_AGE))
                && now.isBefore(c.firstScoredAt().plus(NEW_TO_USER));
    }
}
