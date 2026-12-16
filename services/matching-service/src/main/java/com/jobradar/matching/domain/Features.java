package com.jobradar.matching.domain;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The feature vector the learned ranker scores and trains on (docs/v2/16-internal-apis.md, ranker).
 * Every value is a plain number so the Python side needs no knowledge of matching's types.
 *
 * @param embeddingFit         embedding fit / 100, in [0, 1]; 0 when unavailable
 * @param bestBulletSimilarity cosine similarity of the single closest bullet
 * @param titleRoleMatch       share of a wanted role's words found in the title (best role), in [0, 1]
 * @param levelMatch           1 fits the user's levels, 0 does not, 0.5 unknown
 * @param locationMatch        1 one of the user's cities, 0.75 remote, 0.5 elsewhere in the region
 * @param watchlisted          1 when the company is on the user's watchlist
 * @param sourcePrior          how good this source's postings have been historically, in [0, 1]
 * @param ageHours             posting age when scored
 * @param descriptionLength    characters in the full description
 * @param llmFit               LLM fit / 100, or null when the posting was not reranked
 */
public record Features(
        double embeddingFit,
        double bestBulletSimilarity,
        double titleRoleMatch,
        double levelMatch,
        double locationMatch,
        double watchlisted,
        double sourcePrior,
        double ageHours,
        double descriptionLength,
        Double llmFit) {

    public Features withLlmFit(Double llmFitScore) {
        return new Features(embeddingFit, bestBulletSimilarity, titleRoleMatch, levelMatch, locationMatch,
                watchlisted, sourcePrior, ageHours, descriptionLength, llmFitScore == null ? null : llmFitScore / 100.0);
    }

    /** The wire form, in the documented key order; {@code llmFit} stays present (as null) when absent. */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("embeddingFit", embeddingFit);
        map.put("bestBulletSimilarity", bestBulletSimilarity);
        map.put("titleRoleMatch", titleRoleMatch);
        map.put("levelMatch", levelMatch);
        map.put("locationMatch", locationMatch);
        map.put("watchlisted", watchlisted);
        map.put("sourcePrior", sourcePrior);
        map.put("ageHours", ageHours);
        map.put("descriptionLength", descriptionLength);
        map.put("llmFit", llmFit);
        return map;
    }
}
