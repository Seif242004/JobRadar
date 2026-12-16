"""The /score use case."""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
from uuid import UUID

from jobradar_ranker.application.model_registry import ModelRegistry
from jobradar_ranker.domain.features import FeatureVector
from jobradar_ranker.domain.heuristic import HEURISTIC_VERSION, heuristic_score
from jobradar_ranker.ml.model import score as model_score


@dataclass(frozen=True, slots=True)
class ScoreResult:
    model: str
    scores: list[float]

    @property
    def model_kind(self) -> str:
        """Low-cardinality label for metrics: global, user or heuristic."""
        return self.model.split("-", 1)[0]


class ScoringService:
    def __init__(self, registry: ModelRegistry) -> None:
        self._registry = registry

    def score(self, user_id: UUID | None, features: Sequence[FeatureVector]) -> ScoreResult:
        artifact = self._registry.resolve(user_id)
        if artifact is None:
            return ScoreResult(HEURISTIC_VERSION, [heuristic_score(f) for f in features])
        return ScoreResult(artifact.model_version, model_score(artifact.model, features))
