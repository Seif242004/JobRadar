package com.jobradar.llmgateway.api;

import com.jobradar.llmgateway.application.EmbeddingResult;
import com.jobradar.llmgateway.domain.Attempt;
import com.jobradar.llmgateway.domain.Usage;
import java.util.List;

/** Response of {@code POST /v1/embeddings}. */
public record EmbeddingResponseBody(String provider, String model, int dimensions, List<float[]> vectors, Usage usage,
        List<Attempt> attempts, boolean cached) {

    static EmbeddingResponseBody from(EmbeddingResult r) {
        return new EmbeddingResponseBody(r.provider(), r.model(), r.dimensions(), r.vectors(), r.usage(), r.attempts(),
                r.cached());
    }
}
