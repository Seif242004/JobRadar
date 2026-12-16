package com.jobradar.matching.application.port;

import java.util.List;
import java.util.UUID;

/** llm-gateway's {@code /v1/embeddings}: one 1024-float vector per input, L2-normalised. */
public interface EmbeddingGateway {

    int DIMENSIONS = 1024;

    /**
     * @param userId the user the cost is booked to, or null for catalog work
     * @throws DownstreamException when no vectors can be produced
     */
    Embeddings embed(List<String> inputs, UUID userId);

    record Embeddings(String model, List<float[]> vectors) {}
}
