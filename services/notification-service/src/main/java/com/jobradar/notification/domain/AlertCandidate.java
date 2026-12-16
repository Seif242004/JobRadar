package com.jobradar.notification.domain;

import com.jobradar.contracts.events.Band;
import java.time.Instant;
import java.util.UUID;

/**
 * What is known about one (user, posting) pair from {@code match.scored} and {@code cv.tailored},
 * which can arrive in either order. A field from the event that has not arrived yet is null.
 *
 * @param postedAt      the posting's age reference: the event's time minus its {@code ageMinutes}
 * @param firstScoredAt when the first match.scored was seen; the wait for a CV runs from here
 * @param outcome       what has already been done, or null
 */
public record AlertCandidate(
        UUID userId,
        UUID postingId,
        Band band,
        boolean eligible,
        Double fitScore,
        Instant postedAt,
        Instant firstScoredAt,
        UUID cvVersionId,
        Double atsScore,
        AlertOutcome outcome) {

    public boolean scored() {
        return band != null && postedAt != null && firstScoredAt != null;
    }

    public boolean cvReady() {
        return cvVersionId != null;
    }
}
