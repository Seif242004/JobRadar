package com.jobradar.matching.application.port;

import com.jobradar.matching.domain.PostingSnapshot;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** {@code posting_embedding}: matching's copy of the catalog, with the posting vectors. */
public interface PostingStore {

    Optional<PostingSnapshot> find(UUID postingId);

    /**
     * Inserts or updates the posting. When {@code contentHash} differs from the stored one the vector is
     * cleared, because it no longer describes the text.
     */
    void upsert(PostingSnapshot posting, String contentHash, Instant now);

    /** The model of the posting's current vector; empty when it has none. */
    Optional<String> embeddingModel(UUID postingId);

    /** Hash of the text the stored row was built from; empty for an unknown posting. */
    Optional<String> contentHash(UUID postingId);

    void saveEmbedding(UUID postingId, float[] vector, String model, Instant now);

    /** @return false when the posting is unknown */
    boolean markClosed(UUID postingId, Instant closedAt);

    /**
     * Open postings dated on or after {@code since} (their own date when known, else first seen), without
     * their descriptions: enough for {@code EligibilityFilter.ruledOut} to drop most of them.
     */
    List<PostingSnapshot> outlinesOpenSince(Instant since);

    /** The postings with these ids, descriptions included; unknown ids are skipped. */
    List<PostingSnapshot> findAll(Collection<UUID> postingIds);

    /** The model of each posting's current vector; postings without one are missing. */
    Map<UUID, String> embeddingModels(Collection<UUID> postingIds);

    /** Up to {@code limit} open postings whose vector is missing or of another model than {@code model}, newest first. */
    List<PostingSnapshot> staleOpen(String model, int limit);

    /** Open postings nearest to the query vector, among those embedded by the same model. */
    List<SimilarPosting> nearestOpen(float[] query, String model, int limit);

    /**
     * Reads the facets and the brief of up to {@code batch} rows stored before them (or under older rules).
     *
     * @return how many rows were updated; 0 when none are left
     */
    int backfillFacets(int batch);

    record SimilarPosting(UUID postingId, String title, String companyName, double similarity) {}
}
