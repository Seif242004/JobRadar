"""The (user, posting) feature vector and its fixed normalisation.

matching-service computes the ten raw features when it scores a match and stores the vector it
showed the user. Raw values live on very different scales (a cosine similarity in [-1, 1], an age in
hours that can reach thousands, a description length in characters), so before they reach the
network every feature is mapped to roughly [0, 1] by a fixed, versioned formula.

The normalisation is *fixed*, not learned from the data (no running mean/std): the same raw vector
always maps to the same input, training and serving cannot drift apart, and a model artifact stays
valid as long as its ``FEATURE_SPEC_VERSION`` matches.
"""

from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Any

FEATURE_SPEC_VERSION = 1

#: Raw feature names, exactly as they appear on the wire (docs/v2/16-internal-apis.md).
RAW_FEATURES: tuple[str, ...] = (
    "embeddingFit",
    "bestBulletSimilarity",
    "titleRoleMatch",
    "levelMatch",
    "locationMatch",
    "watchlisted",
    "sourcePrior",
    "ageHours",
    "descriptionLength",
    "llmFit",
)

#: Model inputs after normalisation. ``llmFit`` is optional, so it becomes two inputs: the value
#: (0 when missing) and an indicator that tells the network whether the value is real.
MODEL_INPUTS: tuple[str, ...] = (
    "embeddingFit",
    "bestBulletSimilarity",
    "titleRoleMatch",
    "levelMatch",
    "locationMatch",
    "watchlisted",
    "sourcePrior",
    "ageLog",
    "descriptionLengthLog",
    "llmFit",
    "llmFitPresent",
)
INPUT_DIM = len(MODEL_INPUTS)

# A 30-day-old posting maps to 1.0; older ones keep growing slowly up to the cap.
AGE_SCALE_HOURS = 720.0
AGE_CAP = 2.0
# A 10 000-character description maps to 1.0; most postings are 1-6 k characters.
DESCRIPTION_SCALE_CHARS = 10_000.0
DESCRIPTION_CAP = 1.5


def _clamp(value: float, low: float, high: float) -> float:
    if math.isnan(value):
        return low
    return max(low, min(high, value))


@dataclass(frozen=True, slots=True)
class FeatureVector:
    """Raw features for one (user, posting) pair, as computed by matching-service."""

    embedding_fit: float = 0.0
    best_bullet_similarity: float = 0.0
    title_role_match: float = 0.0
    level_match: float = 0.0
    location_match: float = 0.0
    watchlisted: float = 0.0
    source_prior: float = 0.0
    age_hours: float = 0.0
    description_length: float = 0.0
    llm_fit: float | None = None

    @classmethod
    def from_wire(cls, data: dict[str, Any]) -> FeatureVector:
        """Builds a vector from the camelCase JSON map; missing keys default to 0 (llmFit to None)."""

        def num(key: str) -> float:
            value = data.get(key)
            return float(value) if isinstance(value, int | float) and not isinstance(value, bool) else 0.0

        llm = data.get("llmFit")
        return cls(
            embedding_fit=num("embeddingFit"),
            best_bullet_similarity=num("bestBulletSimilarity"),
            title_role_match=num("titleRoleMatch"),
            level_match=num("levelMatch"),
            location_match=num("locationMatch"),
            watchlisted=num("watchlisted"),
            source_prior=num("sourcePrior"),
            age_hours=num("ageHours"),
            description_length=num("descriptionLength"),
            llm_fit=float(llm) if isinstance(llm, int | float) and not isinstance(llm, bool) else None,
        )

    def to_wire(self) -> dict[str, float | None]:
        return {
            "embeddingFit": self.embedding_fit,
            "bestBulletSimilarity": self.best_bullet_similarity,
            "titleRoleMatch": self.title_role_match,
            "levelMatch": self.level_match,
            "locationMatch": self.location_match,
            "watchlisted": self.watchlisted,
            "sourcePrior": self.source_prior,
            "ageHours": self.age_hours,
            "descriptionLength": self.description_length,
            "llmFit": self.llm_fit,
        }


def normalise(features: FeatureVector) -> list[float]:
    """Maps a raw vector to the ``INPUT_DIM`` model inputs, in ``MODEL_INPUTS`` order.

    - similarities (embedding fit, best bullet) are cosines: clamped to [-1, 1];
    - match flags and priors are already in [0, 1]: clamped there;
    - age and description length are heavy-tailed counts: ``log1p(x) / log1p(scale)``, so that the
      difference between 1 h and 24 h matters far more than between 500 h and 524 h, then capped;
    - llmFit is 0 when absent plus a 0/1 presence indicator, so "no LLM opinion" is never
      confused with "the LLM thinks this is a terrible fit".
    """
    age = _clamp(math.log1p(max(0.0, features.age_hours)) / math.log1p(AGE_SCALE_HOURS), 0.0, AGE_CAP)
    length = _clamp(
        math.log1p(max(0.0, features.description_length)) / math.log1p(DESCRIPTION_SCALE_CHARS),
        0.0,
        DESCRIPTION_CAP,
    )
    llm_present = features.llm_fit is not None and not math.isnan(features.llm_fit)
    return [
        _clamp(features.embedding_fit, -1.0, 1.0),
        _clamp(features.best_bullet_similarity, -1.0, 1.0),
        _clamp(features.title_role_match, 0.0, 1.0),
        _clamp(features.level_match, 0.0, 1.0),
        _clamp(features.location_match, 0.0, 1.0),
        _clamp(features.watchlisted, 0.0, 1.0),
        _clamp(features.source_prior, 0.0, 1.0),
        age,
        length,
        _clamp(features.llm_fit, 0.0, 1.0) if llm_present and features.llm_fit is not None else 0.0,
        1.0 if llm_present else 0.0,
    ]
