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
 * past the hour), and then falls back to an ordinary hot push. Warm matches are batched. Each posting
 * produces at most one push.
 */
public final class MatchAlertPolicy {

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
        if (c.band() == Band.WARM && c.outcome() == null) {
            return AlertDecision.BATCH;
        }
        return AlertDecision.NOTHING;
    }
}
