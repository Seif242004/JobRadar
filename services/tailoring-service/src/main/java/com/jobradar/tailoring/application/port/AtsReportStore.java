package com.jobradar.tailoring.application.port;

import com.jobradar.tailoring.application.BaseCvScore;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The {@code ats_report} table: base CV scores per (user, posting), a cache of {@code GET /ats}. */
public interface AtsReportStore {

    /** Replaces the user's scores for the posting. */
    void replace(UUID userId, UUID postingId, List<BaseCvScore> scores, Instant at);

    /** Scores computed at or after {@code since}; empty when there are none (or they are older). */
    List<BaseCvScore> find(UUID userId, UUID postingId, Instant since);

    int deleteByUser(UUID userId);
}
