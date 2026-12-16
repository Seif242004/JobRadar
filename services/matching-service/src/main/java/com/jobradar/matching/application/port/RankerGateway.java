package com.jobradar.matching.application.port;

import java.util.Map;
import java.util.UUID;

/** ranker-service's {@code /score}: the learned ranker (docs/v2/08-ai-agent.md, section 3). */
public interface RankerGateway {

    /**
     * @return the score in [0, 1] and the model that produced it
     * @throws DownstreamException when the ranker cannot answer
     */
    Score score(UUID userId, UUID postingId, Map<String, Object> features);

    record Score(String model, double score) {}
}
