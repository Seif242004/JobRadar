"""SQLAlchemy implementations of the application's repository ports."""

from __future__ import annotations

import uuid
from datetime import UTC, datetime
from typing import Any
from uuid import UUID

from sqlalchemy import Engine, func, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import sessionmaker

from jobradar_ranker.application.ports import RunScope, RunStatus, TrainingRun
from jobradar_ranker.domain.features import FeatureVector
from jobradar_ranker.domain.feedback import FeedbackKind, FeedbackSample
from jobradar_ranker.infra.db import FeedbackSampleRow, TrainingRunRow


def _utc(value: datetime) -> datetime:
    """SQLite drops the zone; everything in this service is UTC, so re-attach it."""
    return value if value.tzinfo else value.replace(tzinfo=UTC)


class SqlFeedbackRepository:
    def __init__(self, engine: Engine) -> None:
        self._sessions = sessionmaker(engine, expire_on_commit=False)

    def exists(self, event_id: UUID) -> bool:
        with self._sessions() as session:
            return session.get(FeedbackSampleRow, event_id) is not None

    def add(self, sample: FeedbackSample) -> bool:
        row = FeedbackSampleRow(
            event_id=sample.event_id,
            user_id=sample.user_id,
            posting_id=sample.posting_id,
            kind=sample.kind.value,
            features=sample.features.to_wire(),
            created_at=sample.created_at,
        )
        try:
            with self._sessions.begin() as session:
                session.add(row)
        except IntegrityError:
            return False  # another consumer stored the same eventId first
        return True

    def list_all(self) -> list[FeedbackSample]:
        return self._query(select(FeedbackSampleRow).order_by(FeedbackSampleRow.created_at))

    def list_for_user(self, user_id: UUID) -> list[FeedbackSample]:
        return self._query(
            select(FeedbackSampleRow)
            .where(FeedbackSampleRow.user_id == user_id)
            .order_by(FeedbackSampleRow.created_at)
        )

    def users_with_at_least(self, count: int) -> list[UUID]:
        stmt = (
            select(FeedbackSampleRow.user_id)
            .group_by(FeedbackSampleRow.user_id)
            .having(func.count() >= count)
            .order_by(FeedbackSampleRow.user_id)
        )
        with self._sessions() as session:
            return list(session.scalars(stmt))

    def count_for_user(self, user_id: UUID) -> int:
        stmt = select(func.count()).select_from(FeedbackSampleRow).where(FeedbackSampleRow.user_id == user_id)
        with self._sessions() as session:
            return int(session.scalar(stmt) or 0)

    def _query(self, stmt: Any) -> list[FeedbackSample]:
        with self._sessions() as session:
            return [
                FeedbackSample(
                    event_id=row.event_id,
                    user_id=row.user_id,
                    posting_id=row.posting_id,
                    kind=FeedbackKind(row.kind),
                    features=FeatureVector.from_wire(row.features),
                    created_at=_utc(row.created_at),
                )
                for row in session.scalars(stmt)
            ]


class SqlTrainingRunRepository:
    def __init__(self, engine: Engine) -> None:
        self._sessions = sessionmaker(engine, expire_on_commit=False)

    def create(self, scope: RunScope, user_id: UUID | None) -> TrainingRun:
        row = TrainingRunRow(
            id=uuid.uuid4(),
            scope=scope.value,
            user_id=user_id,
            started_at=datetime.now(UTC),
            samples=0,
            pairs=0,
            metrics={},
            status=RunStatus.QUEUED.value,
        )
        with self._sessions.begin() as session:
            session.add(row)
        return _to_run(row)

    def mark_running(self, run_id: UUID) -> None:
        with self._sessions.begin() as session:
            row = session.get(TrainingRunRow, run_id)
            if row is not None:
                row.status = RunStatus.RUNNING.value
                row.started_at = datetime.now(UTC)

    def finish(
        self,
        run_id: UUID,
        status: RunStatus,
        samples: int,
        pairs: int,
        metrics: dict[str, Any],
        model_version: str | None,
    ) -> None:
        with self._sessions.begin() as session:
            row = session.get(TrainingRunRow, run_id)
            if row is None:
                return
            row.status = status.value
            row.samples = samples
            row.pairs = pairs
            row.metrics = metrics
            row.model_version = model_version
            row.finished_at = datetime.now(UTC)

    def get(self, run_id: UUID) -> TrainingRun | None:
        with self._sessions() as session:
            row = session.get(TrainingRunRow, run_id)
            return _to_run(row) if row else None

    def latest_succeeded(self, scope: RunScope, user_id: UUID | None) -> TrainingRun | None:
        stmt = (
            _scoped(select(TrainingRunRow), scope, user_id)
            .where(TrainingRunRow.status == RunStatus.SUCCEEDED.value)
            .order_by(TrainingRunRow.finished_at.desc())
            .limit(1)
        )
        with self._sessions() as session:
            row = session.scalars(stmt).first()
            return _to_run(row) if row else None

    def count_succeeded(self, scope: RunScope, user_id: UUID | None) -> int:
        stmt = _scoped(select(func.count()).select_from(TrainingRunRow), scope, user_id).where(
            TrainingRunRow.status == RunStatus.SUCCEEDED.value
        )
        with self._sessions() as session:
            return int(session.scalar(stmt) or 0)

    def list_recent(self, limit: int, scope: RunScope | None, user_id: UUID | None) -> list[TrainingRun]:
        stmt = select(TrainingRunRow).order_by(TrainingRunRow.started_at.desc()).limit(limit)
        if scope is not None:
            stmt = stmt.where(TrainingRunRow.scope == scope.value)
        if user_id is not None:
            stmt = stmt.where(TrainingRunRow.user_id == user_id)
        with self._sessions() as session:
            return [_to_run(row) for row in session.scalars(stmt)]


def _scoped(stmt: Any, scope: RunScope, user_id: UUID | None) -> Any:
    stmt = stmt.where(TrainingRunRow.scope == scope.value)
    if user_id is None:
        return stmt.where(TrainingRunRow.user_id.is_(None))
    return stmt.where(TrainingRunRow.user_id == user_id)


def _to_run(row: TrainingRunRow) -> TrainingRun:
    return TrainingRun(
        id=row.id,
        scope=RunScope(row.scope),
        user_id=row.user_id,
        started_at=_utc(row.started_at),
        finished_at=_utc(row.finished_at) if row.finished_at else None,
        samples=row.samples,
        pairs=row.pairs,
        metrics=dict(row.metrics or {}),
        model_version=row.model_version,
        status=RunStatus(row.status),
    )
