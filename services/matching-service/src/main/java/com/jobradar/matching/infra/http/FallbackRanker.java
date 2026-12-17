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
 * Leaves ranker-service alone for a cool-down after it fails, answering "unavailable" straight away,
 * so a deployment without it (the one-JVM free deploy) does not pay a failed call per match. The
 * scorer then stands in with the ranker's heuristic ({@link HeuristicRanker}).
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
        if (now.isBefore(retryAt.get())) {
            throw new DownstreamException(RankerServiceClient.SERVICE, DownstreamException.UNAVAILABLE,
                    "cooling down after a failure");
        }
        try {
            return remote.score(userId, postingId, features);
        } catch (DownstreamException e) {
            if (retryAt.getAndSet(now.plus(COOL_DOWN)).equals(Instant.MIN)) {
                log.info("ranker-service unavailable ({}); ranking with {} for now", e.reason(),
                        HeuristicRanker.VERSION);
            }
            throw e;
        }
    }
}
