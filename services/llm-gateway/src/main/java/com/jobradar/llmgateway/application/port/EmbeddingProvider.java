package com.jobradar.llmgateway.application.port;

import com.jobradar.llmgateway.domain.EmbeddingRequest;
import com.jobradar.llmgateway.domain.EmbeddingResponse;

/** A wire protocol adapter for text embeddings. */
public interface EmbeddingProvider {

    String id();

    EmbeddingResponse embed(EmbeddingRequest request);
}
