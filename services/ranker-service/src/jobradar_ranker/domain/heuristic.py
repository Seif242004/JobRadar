"""Transparent fallback scorer used until a trained model exists.

A weighted sum of normalised features. The weights encode the product's prior belief (semantic fit
matters most, then whether the title and level match) and add up to 1, so the score is in [0, 1]
and every point of it can be explained to the user. When llmFit is missing its weight is spread over
the other features instead of counting as 0.
"""

from __future__ import annotations

from types import MappingProxyType

from jobradar_ranker.domain.features import AGE_CAP, FeatureVector, normalise

HEURISTIC_VERSION = "heuristic-v1"

WEIGHTS: MappingProxyType[str, float] = MappingProxyType(
    {
        "embeddingFit": 0.30,
        "bestBulletSimilarity": 0.15,
        "titleRoleMatch": 0.15,
        "levelMatch": 0.08,
        "locationMatch": 0.08,
        "watchlisted": 0.04,
        "sourcePrior": 0.05,
        "freshness": 0.05,
        "llmFit": 0.10,
    }
)


def heuristic_score(features: FeatureVector) -> float:
    x = normalise(features)
    # Similarities can be negative; for a score a negative cosine is simply "no fit".
    parts = {
        "embeddingFit": max(0.0, x[0]),
        "bestBulletSimilarity": max(0.0, x[1]),
        "titleRoleMatch": x[2],
        "levelMatch": x[3],
        "locationMatch": x[4],
        "watchlisted": x[5],
        "sourcePrior": x[6],
        # ageLog is 0 for a brand-new posting and 1 at 30 days: freshness is its complement.
        "freshness": max(0.0, 1.0 - x[7] / (AGE_CAP / 2)),
    }
    llm_present = x[10] > 0.5
    if llm_present:
        parts["llmFit"] = x[9]
    total_weight = sum(WEIGHTS[name] for name in parts)
    score = sum(WEIGHTS[name] * value for name, value in parts.items()) / total_weight
    return max(0.0, min(1.0, score))
