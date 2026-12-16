package com.jobradar.notification.domain;

/**
 * What the morning digest reports.
 *
 * @param newHot           eligible hot matches since the previous digest
 * @param newWarm          eligible warm matches since the previous digest
 * @param pendingApprovals proposed applications waiting in the review queue
 * @param followUpsDue     sent applications with no answer for a week or more
 */
public record DigestSummary(int newHot, int newWarm, int pendingApprovals, int followUpsDue) {

    /** Nothing to say: no digest is sent, so a quiet day costs no notification. */
    public boolean isEmpty() {
        return newHot == 0 && newWarm == 0 && pendingApprovals == 0 && followUpsDue == 0;
    }
}
