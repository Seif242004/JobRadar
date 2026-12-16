package com.jobradar.ingestion.api;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.JobType;
import com.jobradar.ingestion.domain.Level;
import com.jobradar.ingestion.domain.Posting;
import java.time.Instant;
import java.util.UUID;

/** A row of {@code GET /postings}: everything but the description, which the detail call returns. */
public record PostingSummary(
        UUID id,
        String source,
        String companyName,
        String title,
        String location,
        RemotePolicy remotePolicy,
        Level level,
        JobType jobType,
        ApplyChannel applyChannel,
        String applyUrl,
        Instant postedAt,
        Instant firstSeenAt,
        Instant closedAt,
        Instant deadline,
        PostingResponse.Trust trust) {

    static PostingSummary of(Posting p) {
        return new PostingSummary(p.id(), p.source(), p.companyName(), p.title(), p.location(), p.remotePolicy(),
                p.level(), p.jobType(), p.applyChannel(), p.applyUrl(), p.postedAt(), p.firstSeenAt(), p.closedAt(),
                p.deadline(), PostingResponse.trust(p));
    }
}
