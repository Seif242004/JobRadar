"""Database schema and engine.

The ranker owns a tiny schema (two tables), so instead of Alembic it creates missing tables on
startup with ``create_all``, which is idempotent. The first change to an existing column is the
point to introduce Alembic; until then a migration framework would be ceremony.
"""

from __future__ import annotations

from datetime import datetime
from typing import Any
from uuid import UUID

from sqlalchemy import JSON, DateTime, Engine, Index, Integer, String, Uuid, create_engine, text
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column
from sqlalchemy.pool import StaticPool

# jsonb on Postgres (indexable, compact), plain JSON elsewhere (SQLite in tests).
JsonType = JSON().with_variant(JSONB(), "postgresql")


class Base(DeclarativeBase):
    pass


class TrainingRunRow(Base):
    __tablename__ = "training_run"

    id: Mapped[UUID] = mapped_column(Uuid, primary_key=True)
    scope: Mapped[str] = mapped_column(String(16))
    user_id: Mapped[UUID | None] = mapped_column(Uuid, nullable=True)
    started_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    finished_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    samples: Mapped[int] = mapped_column(Integer, default=0)
    pairs: Mapped[int] = mapped_column(Integer, default=0)
    metrics: Mapped[dict[str, Any]] = mapped_column(JsonType, default=dict)
    model_version: Mapped[str | None] = mapped_column(String(80), nullable=True)
    status: Mapped[str] = mapped_column(String(16))

    __table_args__ = (
        Index("ix_training_run_scope_user_status", "scope", "user_id", "status", "finished_at"),
    )


class FeedbackSampleRow(Base):
    __tablename__ = "feedback_sample"

    # The Kafka eventId doubles as the primary key: inserting a redelivered event violates it,
    # which is what makes the consumer idempotent without a separate processed_event table.
    event_id: Mapped[UUID] = mapped_column(Uuid, primary_key=True)
    user_id: Mapped[UUID] = mapped_column(Uuid)
    posting_id: Mapped[UUID] = mapped_column(Uuid)
    kind: Mapped[str] = mapped_column(String(16))
    features: Mapped[dict[str, Any]] = mapped_column(JsonType)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))

    __table_args__ = (Index("ix_feedback_sample_user_created", "user_id", "created_at"),)


def make_engine(url: str) -> Engine:
    if url.startswith("sqlite"):
        # SQLite is for tests and local runs; an in-memory database must share one connection.
        if ":memory:" in url:
            return create_engine(url, connect_args={"check_same_thread": False}, poolclass=StaticPool)
        return create_engine(url, connect_args={"check_same_thread": False})
    return create_engine(url, pool_pre_ping=True, pool_size=5, max_overflow=5)


def migrate(engine: Engine) -> None:
    Base.metadata.create_all(engine)


def ping(engine: Engine) -> bool:
    try:
        with engine.connect() as conn:
            conn.execute(text("select 1"))
        return True
    except Exception:
        return False
