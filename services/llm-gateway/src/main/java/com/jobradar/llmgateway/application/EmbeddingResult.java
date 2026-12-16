package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.domain.Attempt;
import com.jobradar.llmgateway.domain.Usage;
import java.util.List;

/** Vectors of exactly {@code dimensions} floats, L2-normalised, one per input in input order. */
public record EmbeddingResult(String provider, String model, int dimensions, List<float[]> vectors, Usage usage,
        List<Attempt> attempts, boolean cached) {}
