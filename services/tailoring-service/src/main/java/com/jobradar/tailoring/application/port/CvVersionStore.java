package com.jobradar.tailoring.application.port;

import com.jobradar.tailoring.application.CvVersion;
import com.jobradar.tailoring.application.TailoredCv;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The {@code cv_version} table. */
public interface CvVersionStore {

    void insert(CvVersion pending);

    /** Stores the result of a successful run and returns the READY version. */
    CvVersion markReady(UUID id, TailoredCv result, Instant at);

    CvVersion markFailed(UUID id, String error, Instant at);

    Optional<CvVersion> find(UUID id);

    /**
     * Whether the user already has a READY version for the posting, or one still PENDING since
     * {@code pendingSince} (an older PENDING row belongs to a run that crashed).
     */
    boolean hasLiveVersion(UUID userId, UUID postingId, Instant pendingSince);

    /** Newest first; {@code afterId} is the last ID of the previous page (IDs are time-ordered UUIDv7). */
    List<CvVersion> list(UUID userId, UUID postingId, UUID afterId, int limit);

    int deleteByUser(UUID userId);
}
