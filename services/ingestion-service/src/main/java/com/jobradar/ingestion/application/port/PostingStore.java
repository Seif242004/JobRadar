package com.jobradar.ingestion.application.port;

import com.jobradar.ingestion.application.SourceStats;
import com.jobradar.ingestion.domain.Posting;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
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

    /**
     * What the catalog knows about these listings of one source, by external ID, without reading the
     * postings themselves. A listing merged into another source's posting is found under its own ID.
     */
    Map<String, Listed> findListed(String source, Collection<String> externalIds);

    /** Marks open postings as seen now, when their listings have not changed. */
    void markSeen(Collection<UUID> ids, Instant seenAt);

    /** Remembers the fingerprint of the posting's own listing (see {@code ListingFingerprint}). */
    void recordListing(UUID id, String fingerprint);

    /** Remembers that a listing of another source is this posting, and its fingerprint. */
    void recordAlias(String source, String externalId, UUID postingId, String fingerprint);

    /**
     * A listing already in the catalog.
     *
     * @param fingerprint of the listing when last stored; null for one stored before fingerprints existed
     * @param sourceKey   the source that lists the posting; the canonical posting's own for an alias
     * @param closeReason why the posting was closed; null while it is open
     * @param alias       the listing was merged into another source's posting
     */
    record Listed(UUID postingId, String fingerprint, String sourceKey, boolean open, String closeReason, boolean alias) {}

    /** Open jobs of every source and how many of them were first seen at or after {@code since}. */
    List<SourceStats.PerSource> countOpenBySource(Instant since);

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
