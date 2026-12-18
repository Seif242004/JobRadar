package com.jobradar.matching.application;

import com.jobradar.contracts.events.PostingIngested;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.PostingCatalog;
import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.PostingSnapshot;
import com.jobradar.matching.domain.UserMatchingProfile;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Reacts to the posting catalog: fetches a new or changed posting, stores and embeds it, then scores it
 * for every active user.
 */
@Service
public class PostingIndexer {

    private static final Logger log = LoggerFactory.getLogger(PostingIndexer.class);

    private final PostingCatalog catalog;
    private final PostingStore postings;
    private final UserProfileStore users;
    private final EmbeddingService embeddings;
    private final MatchScorer scorer;
    private final Clock clock;

    public PostingIndexer(PostingCatalog catalog, PostingStore postings, UserProfileStore users,
            EmbeddingService embeddings, MatchScorer scorer, Clock clock) {
        this.catalog = catalog;
        this.postings = postings;
        this.users = users;
        this.embeddings = embeddings;
        this.scorer = scorer;
        this.clock = clock;
    }

    /**
     * A new posting. When ingestion cannot be reached the event's own fields are enough to place and
     * date the posting, so it is scored without its description rather than not at all; the
     * {@code posting.updated} that follows enrichment brings the full text.
     */
    public void onIngested(PostingIngested event) {
        List<String> degraded = new ArrayList<>();
        Optional<PostingSnapshot> fetched;
        try {
            fetched = catalog.find(event.postingId());
        } catch (DownstreamException e) {
            log.warn("Ingestion unavailable for posting {}; scoring from the event alone", event.postingId());
            degraded.add("ingestion:" + e.reason());
            fetched = Optional.of(fromEvent(event));
        }
        fetched.ifPresentOrElse(
                posting -> index(posting, degraded),
                () -> log.info("Posting {} is unknown to ingestion (rolled back?); dropped", event.postingId()));
    }

    /** A known posting changed. Without ingestion there is nothing to update from, so this one retries. */
    public void onUpdated(UUID postingId) {
        catalog.find(postingId).ifPresentOrElse(
                posting -> index(posting, new ArrayList<>()),
                () -> log.info("Updated posting {} is unknown to ingestion; dropped", postingId));
    }

    public void onClosed(UUID postingId, Instant closedAt) {
        if (!postings.markClosed(postingId, closedAt)) {
            log.debug("Closed posting {} was never indexed", postingId);
        }
    }

    private void index(PostingSnapshot fetched, List<String> degraded) {
        Instant now = clock.instant();
        String hash = Hashing.sha256(fetched.modelText());
        // An unchanged text (a trust or deadline update) keeps the LLM verdicts: they only read the text.
        boolean textUnchanged = postings.contentHash(fetched.id()).map(hash::equals).orElse(false);
        PostingSnapshot stored = truncated(fetched);
        postings.upsert(stored, hash, now);
        if (stored.closed()) {
            return;
        }
        try {
            embeddings.ensurePosting(stored);
        } catch (DownstreamException e) {
            log.info("Posting {} not embedded: {}", stored.id(), e.getMessage());
            degraded.add("embedding:" + e.reason());
        }
        List<UserMatchingProfile> everyone = users.findAll();
        // Bullets embedded by another model (before an AI key was set) would find no neighbours.
        for (UserMatchingProfile user : everyone) {
            try {
                embeddings.ensureBullets(user.userId());
            } catch (DownstreamException e) {
                log.debug("Bullets of {} not embedded: {}", user.userId(), e.getMessage());
            }
        }
        ScoreOptions options = new ScoreOptions(textUnchanged, degraded);
        int scored = FanOut.forEach(everyone, "posting " + stored.id() + " for user",
                user -> scorer.score(user, stored, options));
        log.info("Scored posting {} for {} of {} users", stored.id(), scored, everyone.size());
    }

    /** Stores only the start of the description, but remembers how long the whole one was. */
    static PostingSnapshot truncated(PostingSnapshot p) {
        int length = p.description() == null ? 0 : p.description().length();
        return new PostingSnapshot(p.id(), p.title(), p.companyName(), p.location(), p.remotePolicy(), p.level(),
                p.jobType(), PostingSnapshot.truncate(p.description()), Math.max(length, p.descriptionLength()),
                p.source(), p.trustScore(), p.lowTrust(), p.trustFlags(), p.deadline(), p.postedAt(), p.firstSeenAt(),
                p.closedAt());
    }

    private static PostingSnapshot fromEvent(PostingIngested e) {
        return new PostingSnapshot(e.postingId(), e.title(), e.companyName(), e.location(),
                e.remotePolicy() == null ? null : e.remotePolicy().name(), null, null, null, 0, e.source(), null, null,
                e.postedAt(), e.firstSeenAt(), null);
    }
}
