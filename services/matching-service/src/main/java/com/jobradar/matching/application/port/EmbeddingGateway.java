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

    /**
     * @param model    the model that produced the vectors; vectors of different models never compare
     * @param fromMock whether only the gateway's offline mock (a hashed bag of words) answered
     */
    record Embeddings(String model, List<float[]> vectors, boolean fromMock) {

        public Embeddings(String model, List<float[]> vectors) {
            this(model, vectors, false);
        }
    }
}
