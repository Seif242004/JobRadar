package com.jobradar.matching.application;

import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.BulletStore.PendingBullet;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.EmbeddingGateway;
import com.jobradar.matching.application.port.EmbeddingGateway.Embeddings;
import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.domain.PostingSnapshot;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Fills in missing vectors. Callers embed once, up front, before scoring many matches, so a down
 * gateway costs one failed call per event instead of one per (user, posting).
 *
 * <p>Vectors of two models never compare: a hashed bag of words from the offline mock and a real
 * embedding live in different spaces. So once a real model has answered, this service keeps to it:
 * a vector stored by another model counts as missing and is embedded again, and a reply from any
 * other model (the mock standing in while the real provider is rate limited) is refused rather
 * than stored. Without an AI key the mock is the only model and nothing changes.
 */
@Service
public class EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);

    /** Inputs per gateway call: large enough to amortise the round trip, small enough for provider limits. */
    static final int BATCH_SIZE = 32;

    /** How often to ask again which model answers while only the mock has. */
    static final Duration PROBE_EVERY = Duration.ofMinutes(10);

    private final EmbeddingGateway gateway;
    private final PostingStore postings;
    private final BulletStore bullets;
    private final Clock clock;

    /** The real model in use, once one has answered; null while only the mock has. */
    private final AtomicReference<String> realModel = new AtomicReference<>();
    private final AtomicReference<Instant> nextProbe = new AtomicReference<>(Instant.MIN);

    public EmbeddingService(EmbeddingGateway gateway, PostingStore postings, BulletStore bullets, Clock clock) {
        this.gateway = gateway;
        this.postings = postings;
        this.bullets = bullets;
        this.clock = clock;
    }

    /**
     * The real embedding model, asking the gateway at most every {@link #PROBE_EVERY} while it has
     * only answered with the mock.
     *
     * @return the model, or empty while only the mock answers (no AI key) or the gateway is down
     */
    public Optional<String> currentModel() {
        String known = realModel.get();
        if (known != null) {
            return Optional.of(known);
        }
        Instant now = clock.instant();
        Instant due = nextProbe.get();
        if (now.isBefore(due) || !nextProbe.compareAndSet(due, now.plus(PROBE_EVERY))) {
            return Optional.empty();
        }
        try {
            embed(List.of("software engineer"), null);
        } catch (DownstreamException e) {
            log.debug("Embedding probe failed: {}", e.getMessage());
        }
        return Optional.ofNullable(realModel.get());
    }

    /**
     * Embeds the posting unless it already has a vector of the current model for its current text.
     *
     * @return the embedding model, when this call embedded it
     * @throws DownstreamException when llm-gateway cannot embed
     */
    public Optional<String> ensurePosting(PostingSnapshot posting) {
        if (isCurrent(postings.embeddingModel(posting.id()))) {
            return Optional.empty();
        }
        Embeddings result = embed(List.of(posting.modelText()), null);
        postings.saveEmbedding(posting.id(), result.vectors().getFirst(), result.model(), clock.instant());
        return Optional.ofNullable(result.model());
    }

    /** Embeds every posting in the list that has no vector of the current model yet, in batches. */
    public void ensurePostings(List<PostingSnapshot> candidates) {
        Map<UUID, String> models = postings.embeddingModels(candidates.stream().map(PostingSnapshot::id).toList());
        List<PostingSnapshot> missing = candidates.stream()
                .filter(p -> !isCurrent(Optional.ofNullable(models.get(p.id()))))
                .toList();
        for (List<PostingSnapshot> batch : batches(missing)) {
            Embeddings result = embed(batch.stream().map(PostingSnapshot::modelText).toList(), null);
            for (int i = 0; i < batch.size(); i++) {
                postings.saveEmbedding(batch.get(i).id(), result.vectors().get(i), result.model(), clock.instant());
            }
        }
    }

    /**
     * Embeds the user's bullets that were added or changed since they were last embedded, or that
     * were embedded by another model than the current one. The caller has checked that the user agreed.
     */
    public void ensureBullets(UUID userId) {
        List<PendingBullet> pending = bullets.pending(userId, currentModel().orElse(null));
        for (List<PendingBullet> batch : batches(pending)) {
            Embeddings result = embed(batch.stream().map(PendingBullet::text).toList(), userId);
            for (int i = 0; i < batch.size(); i++) {
                bullets.saveEmbedding(batch.get(i).id(), result.vectors().get(i), result.model(), clock.instant());
            }
        }
    }

    /** Whether {@link #ensureBullets} has something to do for this user. */
    public boolean hasPendingBullets(UUID userId) {
        return !bullets.pending(userId, currentModel().orElse(null)).isEmpty();
    }

    /** {@link #ensureBullets} for the users who need it and agreed to it, usually none; one user's failure leaves the others. */
    public void ensureEveryonesBullets() {
        for (UUID userId : bullets.usersWithPending(currentModel().orElse(null))) {
            try {
                ensureBullets(userId);
            } catch (DownstreamException e) {
                log.debug("Bullets of {} not embedded: {}", userId, e.getMessage());
            }
        }
    }

    /** One vector for a free-text query (semantic search), booked to the user, with its model. */
    public Embeddings embedQuery(String query, UUID userId) {
        return embed(List.of(query), userId);
    }

    /** A stored vector counts while no real model is known (nothing better to replace it with) or it is that model's. */
    private boolean isCurrent(Optional<String> storedModel) {
        if (storedModel.isEmpty()) {
            return false;
        }
        String real = realModel.get();
        return real == null || real.equals(storedModel.get());
    }

    private Embeddings embed(List<String> inputs, UUID userId) {
        Embeddings result = gateway.embed(inputs, userId);
        if (result == null || result.vectors() == null || result.vectors().size() != inputs.size()) {
            throw new DownstreamException("llm-gateway", DownstreamException.ERROR, "returned no usable vectors");
        }
        String real = realModel.get();
        if (result.fromMock() || result.model() == null) {
            if (real != null) {
                // The real provider is down or rate limited and the mock stood in: storing its
                // vectors would mix two spaces, so wait for the real one instead.
                throw new DownstreamException("llm-gateway", DownstreamException.UNAVAILABLE,
                        "only the offline mock answered while " + real + " is in use");
            }
            return result;
        }
        if (real == null && realModel.compareAndSet(null, result.model())) {
            log.info("Embedding with {}; vectors of other models are embedded again as they come up", result.model());
            return result;
        }
        if (!result.model().equals(realModel.get())) {
            throw new DownstreamException("llm-gateway", DownstreamException.UNAVAILABLE,
                    result.model() + " answered while " + realModel.get() + " is in use");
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
