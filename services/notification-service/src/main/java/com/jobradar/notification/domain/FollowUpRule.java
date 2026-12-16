package com.jobradar.notification.domain;

import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;

/**
 * An application that left a week ago and got no answer deserves a polite follow-up. The system
 * never sends it itself; it only reminds the user.
 */
public final class FollowUpRule {

    public static final Duration AFTER = Duration.ofDays(7);

    /** Statuses that still wait for the employer. */
    private static final Set<ApplicationStatus> WAITING = EnumSet.of(ApplicationStatus.SENT, ApplicationStatus.APPLIED_MANUALLY);

    private FollowUpRule() {}

    public static boolean isDue(ApplicationStatus status, Instant sentAt, Instant now) {
        return status != null && WAITING.contains(status) && sentAt != null && !sentAt.plus(AFTER).isAfter(now);
    }

    public static Set<ApplicationStatus> waitingStatuses() {
        return EnumSet.copyOf(WAITING);
    }
}
