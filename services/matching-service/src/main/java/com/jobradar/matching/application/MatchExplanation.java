package com.jobradar.matching.application;

import com.jobradar.matching.domain.BlendWeights;
import java.util.List;
import java.util.UUID;

/**
 * Why a match scored what it did, stored with the match and shown to the user.
 *
 * @param eligibility       the hard filters' one-line verdict
 * @param weights           the blend weights actually used (renormalised over the present signals)
 * @param configuredWeights the weights from configuration
 * @param degraded          downstream failures that removed a signal, for example {@code llm-gateway:budget-exhausted}
 * @param bestBullets       the user's nearest bullets and their similarity
 * @param reason            the LLM's one-line reason, or a note on how the fit was computed
 */
public record MatchExplanation(
        String eligibility,
        BlendWeights weights,
        BlendWeights configuredWeights,
        List<String> degraded,
        List<BulletRef> bestBullets,
        String reason) {

    public MatchExplanation {
        degraded = degraded == null ? List.of() : List.copyOf(degraded);
        bestBullets = bestBullets == null ? List.of() : List.copyOf(bestBullets);
    }

    public static MatchExplanation ineligible(String reason) {
        return new MatchExplanation(reason, BlendWeights.NONE, BlendWeights.NONE, List.of(), List.of(), reason);
    }

    public record BulletRef(UUID bulletId, double similarity) {}
}
