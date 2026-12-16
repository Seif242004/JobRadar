package com.jobradar.llmgateway.domain;

import java.util.List;

/** One vector per input, in input order, at whatever size the provider produced. */
public record EmbeddingResponse(String model, List<float[]> vectors, Usage usage) {

    public EmbeddingResponse {
        vectors = List.copyOf(vectors);
        usage = usage == null ? Usage.ZERO : usage;
    }
}
