package com.jobradar.llmgateway.application;

import java.util.List;
import java.util.UUID;

/** {@code POST /v1/embeddings}: texts to embed and the exact vector size the caller stores. */
public record EmbedCommand(String profile, UUID userId, String purpose, List<String> inputs, int dimensions) {

    public static final int DEFAULT_DIMENSIONS = 1024;
}
