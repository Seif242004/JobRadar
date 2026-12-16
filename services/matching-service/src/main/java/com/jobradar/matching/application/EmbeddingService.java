package com.jobradar.matching.application;

import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.BulletStore.PendingBullet;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.EmbeddingGateway;
import com.jobradar.matching.application.port.EmbeddingGateway.Embeddings;
import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.domain.PostingSnapshot;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Fills in missing vectors. Callers embed once, up front, before scoring many matches, so a down
 * gateway costs one failed call per event instead of one per (user, posting).
 */
@Service
public class EmbeddingService {

    /** Inputs per gateway call: large enough to amortise the round trip, small enough for provider limits. */
    static final int BATCH_SIZE = 32;

    private final EmbeddingGateway gateway;
    private final PostingStore postings;
    private final BulletStore bullets;
    private final Clock clock;

    public EmbeddingService(EmbeddingGateway gateway, PostingStore postings, BulletStore bullets, Clock clock) {
        this.gateway = gateway;
        this.postings = postings;
        this.bullets = bullets;
        this.clock = clock;
    }

    /**
     * Embeds the posting unless it already has a vector for its current text.
     *
     * @return the embedding model, when this call embedded it
     * @throws DownstreamException when llm-gateway cannot embed
     */
    public Optional<String> ensurePosting(PostingSnapshot posting) {
        if (postings.embeddingModel(posting.id()).isPresent()) {
            return Optional.empty();
        }
        Embeddings result = embed(List.of(posting.modelText()), null);
        postings.saveEmbedding(posting.id(), result.vectors().getFirst(), result.model(), clock.instant());
        return Optional.ofNullable(result.model());
    }

    /** Embeds every posting in the list that has no vector yet, in batches. */
    public void ensurePostings(List<PostingSnapshot> candidates) {
        List<PostingSnapshot> missing = candidates.stream()
                .filter(p -> postings.embeddingModel(p.id()).isEmpty())
                .toList();
        for (List<PostingSnapshot> batch : batches(missing)) {
            Embeddings result = embed(batch.stream().map(PostingSnapshot::modelText).toList(), null);
            for (int i = 0; i < batch.size(); i++) {
                postings.saveEmbedding(batch.get(i).id(), result.vectors().get(i), result.model(), clock.instant());
            }
        }
    }

    /** Embeds the user's bullets that were added or changed since they were last embedded. */
    public void ensureBullets(UUID userId) {
        List<PendingBullet> pending = bullets.withoutEmbedding(userId);
        for (List<PendingBullet> batch : batches(pending)) {
            Embeddings result = embed(batch.stream().map(PendingBullet::text).toList(), userId);
            for (int i = 0; i < batch.size(); i++) {
                bullets.saveEmbedding(batch.get(i).id(), result.vectors().get(i), result.model(), clock.instant());
            }
        }
    }

    /** One vector for a free-text query (semantic search), booked to the user. */
    public float[] embedQuery(String query, UUID userId) {
        return embed(List.of(query), userId).vectors().getFirst();
    }

    private Embeddings embed(List<String> inputs, UUID userId) {
        Embeddings result = gateway.embed(inputs, userId);
        if (result == null || result.vectors() == null || result.vectors().size() != inputs.size()) {
            throw new DownstreamException("llm-gateway", DownstreamException.ERROR, "returned no usable vectors");
        }
        return result;
    }

    private static <T> List<List<T>> batches(List<T> items) {
        List<List<T>> batches = new ArrayList<>();
        for (int from = 0; from < items.size(); from += BATCH_SIZE) {
            batches.add(items.subList(from, Math.min(items.size(), from + BATCH_SIZE)));
        }
        return batches;
    }
}
