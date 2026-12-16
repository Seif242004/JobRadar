package com.jobradar.ingestion.api;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.JobType;
import com.jobradar.ingestion.domain.Level;
import com.jobradar.ingestion.domain.Posting;
import com.jobradar.ingestion.domain.TrustFlag;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A posting as {@code GET /postings/{id}} and the internal API return it (docs/v2/16-internal-apis.md),
 * plus {@code sourceUrl} and {@code lastSeenAt}, which callers may ignore.
 */
public record PostingResponse(
        UUID id,
        String source,
        String externalId,
        String companyName,
        String title,
        String location,
        RemotePolicy remotePolicy,
        Level level,
        JobType jobType,
        String description,
        String applyUrl,
        ApplyChannel applyChannel,
        String applyEmail,
        String sourceUrl,
        Instant postedAt,
        Instant firstSeenAt,
        Instant lastSeenAt,
        Instant closedAt,
        Instant deadline,
        Trust trust) {

    /** @param lowTrust true below the configured threshold: stored and listed, but shown with a warning */
    public record Trust(double score, List<TrustFlag> flags, boolean lowTrust) {}

    static PostingResponse of(Posting p) {
        return new PostingResponse(p.id(), p.source(), p.externalId(), p.companyName(), p.title(), p.location(),
                p.remotePolicy(), p.level(), p.jobType(), p.description(), p.applyUrl(), p.applyChannel(), p.applyEmail(),
                p.sourceUrl(), p.postedAt(), p.firstSeenAt(), p.lastSeenAt(), p.closedAt(), p.deadline(), trust(p));
    }

    static Trust trust(Posting p) {
        List<TrustFlag> flags = p.trust().flags().stream().filter(f -> f != TrustFlag.LOW_TRUST).toList();
        return new Trust(p.trust().score(), flags, p.trust().lowTrust());
    }
}
