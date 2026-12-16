package com.jobradar.application.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * When silence becomes "ghosted". JobRadar only suggests GHOSTED once {@code after} has passed since
 * the application reached the employer; it never marks it by itself, and it does not let the user mark
 * it earlier (an answer after a week is normal, not ghosting).
 */
public record GhostPolicy(Duration after) {

    public GhostPolicy {
        if (after == null || after.isNegative() || after.isZero()) {
            throw new IllegalArgumentException("ghost-after must be positive");
        }
    }

    public boolean suggests(Application application, Instant now) {
        return ApplicationStateMachine.awaitingReply(application.status()) && mayMark(application, now);
    }

    public boolean mayMark(Application application, Instant now) {
        return application.sentAt() != null && !now.isBefore(application.sentAt().plus(after));
    }

    public Instant suggestedFrom(Application application) {
        return application.sentAt() == null ? null : application.sentAt().plus(after);
    }
}
