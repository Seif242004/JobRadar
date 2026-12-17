package com.jobradar.matching.infra.http;

import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.RankerGateway;
import com.jobradar.matching.domain.HeuristicRanker;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Asks ranker-service and, when it cannot answer, scores with the same heuristic it would use before
 * any training ({@link HeuristicRanker}). After a failure the remote ranker is left alone for a
 * cool-down, so a deployment without it (the one-JVM free deploy) does not pay a failed call per match.
 */
public class FallbackRanker implements RankerGateway {

    private static final Logger log = LoggerFactory.getLogger(FallbackRanker.class);
    static final Duration COOL_DOWN = Duration.ofMinutes(10);

    private final RankerGateway remote;
    private final Clock clock;
    private final AtomicReference<Instant> retryAt = new AtomicReference<>(Instant.MIN);

    public FallbackRanker(RankerGateway remote, Clock clock) {
        this.remote = remote;
        this.clock = clock;
    }

    @Override
    public Score score(UUID userId, UUID postingId, Map<String, Object> features) {
        Instant now = clock.instant();
        if (!now.isBefore(retryAt.get())) {
            try {
                return remote.score(userId, postingId, features);
            } catch (DownstreamException e) {
                if (retryAt.getAndSet(now.plus(COOL_DOWN)).equals(Instant.MIN)) {
                    log.info("ranker-service unavailable ({}); ranking with {} for now", e.reason(),
                            HeuristicRanker.VERSION);
                }
            }
        }
        return new Score(HeuristicRanker.VERSION, HeuristicRanker.score(features));
    }
}
