package com.jobradar.ingestion.domain;

import com.jobradar.contracts.events.RemotePolicy;
import java.time.Instant;

/**
 * A posting after normalisation, apply-channel detection and trust scoring: everything needed to
 * decide whether it is new, an update or a duplicate, and to store it.
 */
public record PreparedPosting(
        String source,
        String externalId,
        String companyName,
        String companyKey,
        String title,
        String location,
        RemotePolicy remotePolicy,
        Level level,
        JobType jobType,
        String description,
        ApplyTarget apply,
        String contentHash,
        Instant postedAt,
        Instant deadline,
        TrustAssessment trust) {}
