"""HTTP request/response models (camelCase on the wire, docs/v2/16-internal-apis.md)."""

from __future__ import annotations

from datetime import datetime
from typing import Any
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field
from pydantic.alias_generators import to_camel

from jobradar_ranker.application.ports import TrainingRun
from jobradar_ranker.domain.features import FeatureVector


class CamelModel(BaseModel):
    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True, extra="ignore")


class Features(CamelModel):
    embedding_fit: float = 0.0
    best_bullet_similarity: float = 0.0
    title_role_match: float = 0.0
    level_match: float = 0.0
    location_match: float = 0.0
    watchlisted: float = 0.0
    source_prior: float = 0.0
    age_hours: float = Field(default=0.0, ge=0)
    description_length: float = Field(default=0.0, ge=0)
    llm_fit: float | None = None

    def to_domain(self) -> FeatureVector:
        return FeatureVector(
            embedding_fit=self.embedding_fit,
            best_bullet_similarity=self.best_bullet_similarity,
            title_role_match=self.title_role_match,
            level_match=self.level_match,
            location_match=self.location_match,
            watchlisted=self.watchlisted,
            source_prior=self.source_prior,
            age_hours=self.age_hours,
            description_length=self.description_length,
            llm_fit=self.llm_fit,
        )


class ScoreItem(CamelModel):
    posting_id: UUID
    features: Features


class ScoreRequest(CamelModel):
    user_id: UUID | None = None
    # matching scores a user's candidate set in one call; the cap bounds request cost.
    items: list[ScoreItem] = Field(max_length=2000)


class ScoredPosting(CamelModel):
    posting_id: UUID
    score: float = Field(ge=0.0, le=1.0)


class ScoreResponse(CamelModel):
    model: str
    scores: list[ScoredPosting]


class TrainRequest(CamelModel):
    user_id: UUID | None = None


class TrainResponse(CamelModel):
    run_id: UUID
    scope: str
    status: str


class RunView(CamelModel):
    id: UUID
    scope: str
    user_id: UUID | None
    started_at: datetime
    finished_at: datetime | None
    samples: int
    pairs: int
    metrics: dict[str, Any]
    model_version: str | None
    status: str

    @classmethod
    def of(cls, run: TrainingRun) -> RunView:
        return cls(
            id=run.id,
            scope=run.scope.value,
            user_id=run.user_id,
            started_at=run.started_at,
            finished_at=run.finished_at,
            samples=run.samples,
            pairs=run.pairs,
            metrics=run.metrics,
            model_version=run.model_version,
            status=run.status.value,
        )


class RunList(CamelModel):
    items: list[RunView]
