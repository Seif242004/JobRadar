"""Interfaces the application layer needs from infrastructure (ports, in hexagonal terms).

Keeping them as Protocols lets the use cases be tested with in-memory fakes and keeps SQLAlchemy,
httpx and boto3 out of the business logic.
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime
from enum import StrEnum
from typing import Any, Protocol
from uuid import UUID

from jobradar_ranker.domain.features import FeatureVector
from jobradar_ranker.domain.feedback import FeedbackSample


class RunScope(StrEnum):
    GLOBAL = "global"
    USER = "user"


class RunStatus(StrEnum):
    QUEUED = "queued"
    RUNNING = "running"
    SUCCEEDED = "succeeded"
    SKIPPED = "skipped"  # not enough data; not an error
    FAILED = "failed"


@dataclass(frozen=True, slots=True)
class TrainingRun:
    id: UUID
    scope: RunScope
    user_id: UUID | None
    started_at: datetime
    finished_at: datetime | None
    samples: int
    pairs: int
    metrics: dict[str, Any]
    model_version: str | None
    status: RunStatus


class FeedbackRepository(Protocol):
    def exists(self, event_id: UUID) -> bool: ...

    def add(self, sample: FeedbackSample) -> bool:
        """Stores the sample; returns False (and changes nothing) if its event id is already stored."""
        ...

    def list_all(self) -> list[FeedbackSample]: ...

    def list_for_user(self, user_id: UUID) -> list[FeedbackSample]: ...

    def users_with_at_least(self, count: int) -> list[UUID]: ...

    def count_for_user(self, user_id: UUID) -> int: ...


class TrainingRunRepository(Protocol):
    def create(self, scope: RunScope, user_id: UUID | None) -> TrainingRun: ...

    def mark_running(self, run_id: UUID) -> None: ...

    def finish(
        self,
        run_id: UUID,
        status: RunStatus,
        samples: int,
        pairs: int,
        metrics: dict[str, Any],
        model_version: str | None,
    ) -> None: ...

    def get(self, run_id: UUID) -> TrainingRun | None: ...

    def latest_succeeded(self, scope: RunScope, user_id: UUID | None) -> TrainingRun | None: ...

    def count_succeeded(self, scope: RunScope, user_id: UUID | None) -> int: ...

    def list_recent(self, limit: int, scope: RunScope | None, user_id: UUID | None) -> list[TrainingRun]: ...


class ArtifactStore(Protocol):
    """Byte storage for model artifacts, keyed by model version."""

    def save(self, model_version: str, data: bytes) -> str: ...

    def load(self, model_version: str) -> bytes | None: ...


class FeatureSource(Protocol):
    """Where the feature vector that was shown for a (user, posting) comes from."""

    def features_for(self, user_id: UUID, posting_id: UUID) -> FeatureVector | None:
        """None when the match does not exist (permanent); raises TransientError when retryable."""
        ...


class TransientError(Exception):
    """A failure worth retrying (timeout, 5xx, unavailable dependency)."""
