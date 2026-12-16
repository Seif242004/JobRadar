package com.jobradar.ingestion.domain;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import java.time.Instant;
import java.util.UUID;

/**
 * A posting in the catalog.
 *
 * @param source      connector type ({@code greenhouse}, {@code gmail}, {@code manual}…)
 * @param sourceKey   the configured source that last listed it ({@code greenhouse:gitlab}); null for manual
 *                    postings. Disappearance from this source's listing closes the posting.
 * @param externalId  ID inside the source; unique together with {@code source}
 * @param missedRuns  consecutive successful runs of {@code sourceKey} that did not list it
 * @param submittedBy the user who added it by hand, or null
 */
public record Posting(
        UUID id,
        String source,
        String sourceKey,
        String externalId,
        UUID companyId,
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
        String contentHash,
        Instant postedAt,
        Instant firstSeenAt,
        Instant lastSeenAt,
        Instant closedAt,
        String closeReason,
        int missedRuns,
        Instant deadline,
        TrustAssessment trust,
        UUID submittedBy) {

    public boolean open() {
        return closedAt == null;
    }

    /** A new catalog entry from a prepared posting first seen at {@code now}. */
    public static Posting create(UUID id, PreparedPosting p, String sourceKey, UUID companyId, Instant now, UUID submittedBy) {
        return new Posting(id, p.source(), sourceKey, p.externalId(), companyId, p.companyName(), p.title(), p.location(),
                p.remotePolicy(), p.level(), p.jobType(), p.description(), p.apply().applyUrl(), p.apply().channel(),
                p.apply().applyEmail(), p.apply().sourceUrl(), p.contentHash(), p.postedAt(), now, now, null, null, 0,
                p.deadline(), p.trust(), submittedBy);
    }

    /**
     * This posting with the source's latest content. Identity, first sighting and the earliest known
     * publication time are kept; the posting counts as seen now and is open again if it was closed.
     */
    public Posting refreshedWith(PreparedPosting p, String newSourceKey, UUID newCompanyId, Instant now) {
        Instant earliestPostedAt = postedAt == null ? p.postedAt()
                : p.postedAt() == null || postedAt.isBefore(p.postedAt()) ? postedAt : p.postedAt();
        return new Posting(id, source, newSourceKey == null ? sourceKey : newSourceKey, externalId,
                newCompanyId == null ? companyId : newCompanyId, p.companyName(), p.title(), p.location(),
                p.remotePolicy(), p.level(), p.jobType(), p.description(), p.apply().applyUrl(), p.apply().channel(),
                p.apply().applyEmail(), p.apply().sourceUrl(), p.contentHash(), earliestPostedAt, firstSeenAt, now,
                null, null, 0, p.deadline(), p.trust(), submittedBy);
    }

    public Posting withLastSeenAt(Instant now) {
        return new Posting(id, source, sourceKey, externalId, companyId, companyName, title, location, remotePolicy,
                level, jobType, description, applyUrl, applyChannel, applyEmail, sourceUrl, contentHash, postedAt,
                firstSeenAt, now, closedAt, closeReason, missedRuns, deadline, trust, submittedBy);
    }

    public Posting withTrust(TrustAssessment newTrust) {
        return new Posting(id, source, sourceKey, externalId, companyId, companyName, title, location, remotePolicy,
                level, jobType, description, applyUrl, applyChannel, applyEmail, sourceUrl, contentHash, postedAt,
                firstSeenAt, lastSeenAt, closedAt, closeReason, missedRuns, deadline, newTrust, submittedBy);
    }

    /** Keeps this posting closed as it was (used when a re-listed posting is still past its deadline). */
    public Posting withClosure(Instant at, String reason) {
        return new Posting(id, source, sourceKey, externalId, companyId, companyName, title, location, remotePolicy,
                level, jobType, description, applyUrl, applyChannel, applyEmail, sourceUrl, contentHash, postedAt,
                firstSeenAt, lastSeenAt, at, reason, missedRuns, deadline, trust, submittedBy);
    }
}
