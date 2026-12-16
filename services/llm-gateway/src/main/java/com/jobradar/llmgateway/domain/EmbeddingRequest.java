package com.jobradar.llmgateway.domain;

import java.util.List;
import java.util.Objects;

/**
 * @param model      the provider's embedding model id
 * @param inputs     texts to embed, in order
 * @param dimensions output size to ask the provider for, or null for the model's native size (the gateway
 *                   fits the result to the caller's size either way)
 */
public record EmbeddingRequest(String model, List<String> inputs, Integer dimensions) {

    public EmbeddingRequest {
        Objects.requireNonNull(model, "model");
        inputs = List.copyOf(inputs);
    }
}
