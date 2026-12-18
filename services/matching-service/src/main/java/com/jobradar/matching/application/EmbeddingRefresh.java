package com.jobradar.matching.application;

import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.PostingSnapshot;
import com.jobradar.matching.domain.UserMatchingProfile;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Moves stored vectors to the real embedding model once one answers, on a background thread: the
 * users' bullets first, then open postings in small paced batches, rescoring each posting so its
 * fit uses the new vectors. Until a posting is done it keeps its old score. With no AI key only the
 * mock answers and this does nothing.
 */
@Component
@ConditionalOnProperty(name = "jobradar.matching.embedding-refresh.enabled", havingValue = "true", matchIfMissing = true)
class EmbeddingRefresh implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingRefresh.class);

    private final EmbeddingService embeddings;
    private final PostingStore postings;
    private final UserProfileStore users;
    private final MatchScorer scorer;
    private final Duration initialDelay;
    private final Duration pause;
    private final Duration idle;

    EmbeddingRefresh(EmbeddingService embeddings, PostingStore postings, UserProfileStore users, MatchScorer scorer,
            @Value("${jobradar.matching.embedding-refresh.initial-delay:PT1M}") Duration initialDelay,
            @Value("${jobradar.matching.embedding-refresh.pause:PT3S}") Duration pause,
            @Value("${jobradar.matching.embedding-refresh.idle:PT30M}") Duration idle) {
        this.embeddings = embeddings;
        this.postings = postings;
        this.users = users;
        this.scorer = scorer;
        this.initialDelay = initialDelay;
        this.pause = pause;
        this.idle = idle;
    }

    @Override
    public void run(ApplicationArguments args) {
        Thread.ofVirtual().name("embedding-refresh").start(this::loop);
    }

    private void loop() {
        // Let startup work (the first refresh, Kafka catch-up) go first.
        sleepQuietly(initialDelay);
        while (!Thread.currentThread().isInterrupted()) {
            try {
                Thread.sleep(runOnce() ? pause : idle);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                log.warn("Embedding refresh failed; trying again later: {}", e.toString());
                sleepQuietly(idle);
            }
        }
    }

    /**
     * Refreshes one batch.
     *
     * @return true when there may be more to do right away
     */
    boolean runOnce() {
        Optional<String> model = embeddings.currentModel();
        if (model.isEmpty()) {
            return false;
        }
        List<UserMatchingProfile> everyone = users.findAll();
        List<PostingSnapshot> stale = postings.staleOpen(model.get(), EmbeddingService.BATCH_SIZE);
        if (stale.isEmpty()) {
            return false;
        }
        try {
            for (UserMatchingProfile user : everyone) {
                embeddings.ensureBullets(user.userId());
            }
            embeddings.ensurePostings(stale);
        } catch (DownstreamException e) {
            log.info("Embedding refresh paused: {}", e.getMessage());
            return false;
        }
        // The text did not change, so cached LLM verdicts stay valid and cost nothing.
        ScoreOptions options = new ScoreOptions(true, List.of());
        for (PostingSnapshot posting : stale) {
            FanOut.forEach(everyone, "posting " + posting.id() + " for user", user -> scorer.score(user, posting, options));
        }
        log.info("Re-embedded and rescored {} postings with {}", stale.size(), model.get());
        return true;
    }

    private static void sleepQuietly(Duration d) {
        try {
            Thread.sleep(d);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
