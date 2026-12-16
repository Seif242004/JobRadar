package com.jobradar.notification.application.port;

import com.jobradar.contracts.events.Band;
import com.jobradar.notification.domain.AlertCandidate;
import com.jobradar.notification.domain.AlertOutcome;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The correlation table that joins match.scored and cv.tailored for one (user, posting), in either order. */
public interface AlertCandidateStore {

    /** Upserts the match fields; the first score time is kept. Returns the merged row. */
    AlertCandidate recordMatch(UUID userId, UUID postingId, Band band, boolean eligible, Double fitScore,
            Instant postedAt, Instant now);

    /** Upserts the CV fields. Returns the merged row. */
    AlertCandidate recordCv(UUID userId, UUID postingId, UUID cvVersionId, double atsScore, Instant now);

    void markOutcome(UUID userId, UUID postingId, AlertOutcome outcome, Instant now);

    /** Schedules a second look (a strong hot match waiting for its CV); null cancels it. */
    void recheckAt(UUID userId, UUID postingId, Instant at);

    /**
     * Claims candidates whose recheck time has come by pushing it {@code lease} ahead, so a second
     * instance skips them and a failed recheck is tried again later. The outcome or a new wait replaces it.
     */
    List<AlertCandidate> claimDueForRecheck(Instant now, Duration lease, int limit);

    /** Eligible matches of a band first scored since {@code since}, for the digest. */
    int countNew(UUID userId, Band band, Instant since);

    int purgeOlderThan(Instant cutoff);
}
