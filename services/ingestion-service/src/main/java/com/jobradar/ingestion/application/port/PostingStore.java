package com.jobradar.ingestion.application.port;

import com.jobradar.ingestion.domain.Posting;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Persistence of the posting catalog. */
public interface PostingStore {

    Optional<Posting> findById(UUID id);

    List<Posting> findByIds(Collection<UUID> ids);

    Optional<Posting> findBySourceAndExternalId(String source, String externalId);

    /**
     * Postings that may be the same job: same apply or source URL (when given), or same content hash
     * first seen at or after {@code hashSince}. The dedupe policy makes the final decision.
     */
    List<Posting> findDuplicateCandidates(String url, String sourceUrl, String contentHash, Instant hashSince);

    void insert(Posting posting);

    void update(Posting posting);

    /**
     * Counts one more missed run for every open posting of {@code sourceKey} not seen since
     * {@code runStartedAt}, and returns the IDs that have now missed at least {@code threshold} runs.
     */
    List<UUID> recordMissedRun(String sourceKey, Instant runStartedAt, int threshold);

    /** Closes an open posting; false when it was already closed. */
    boolean close(UUID id, Instant closedAt, String reason);

    List<UUID> findOpenPastDeadline(Instant now, int limit);

    /**
     * Open postings found by a source (not added by a user) that no source has seen since
     * {@code cutoff}, oldest first.
     */
    List<UUID> findOpenNotSeenSince(Instant cutoff, int limit);

    /**
     * Open postings found by a source (not added by a user) whose apply link is an http(s) address and
     * whose source type is not in {@code skipSources}, due for an apply-link check: never checked, or
     * last checked before {@code checkedBefore}, or before {@code retryBefore} when the last check found
     * the page closed. Never-checked first, then the oldest check.
     */
    List<LinkToCheck> findLinksToCheck(Set<String> skipSources, Instant checkedBefore, Instant retryBefore, int limit);

    /** Records one apply-link check and the number of checks in a row that found the page closed. */
    void recordLinkCheck(UUID id, Instant checkedAt, int misses);

    /** A posting due for an apply-link check. */
    record LinkToCheck(UUID id, String applyUrl, int misses) {}

    /** One page plus one row (see {@link PostingSearch#limit()}). */
    List<Posting> search(PostingSearch search);
}
