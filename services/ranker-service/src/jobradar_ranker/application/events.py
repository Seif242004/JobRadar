"""Kafka wire contracts, mirroring ``EventEnvelope`` and ``FeedbackRecorded`` in jobradar-contracts.

The Java services get compile-time safety from the shared contracts artifact; the Python side
validates the same JSON with Pydantic. Unknown fields are ignored (docs/v2/05-events.md: adding an
optional field is a compatible change).
"""

from __future__ import annotations

from datetime import datetime
from typing import Any
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, ValidationError

from jobradar_ranker.domain.feedback import FeedbackKind

FEEDBACK_RECORDED = "feedback.recorded"


class EventEnvelope(BaseModel):
    model_config = ConfigDict(extra="ignore", frozen=True, populate_by_name=True)

    event_id: UUID = Field(alias="eventId")
    type: str
    version: int = 1
    occurred_at: datetime = Field(alias="occurredAt")
    source: str | None = None
    subject: str | None = None
    data: dict[str, Any] = Field(default_factory=dict)


class FeedbackRecorded(BaseModel):
    model_config = ConfigDict(extra="ignore", frozen=True, populate_by_name=True)

    user_id: UUID = Field(alias="userId")
    posting_id: UUID = Field(alias="postingId")
    kind: FeedbackKind
    fit_score: float | None = Field(default=None, alias="fitScore")


class InvalidEventError(ValueError):
    """The message is not a valid envelope or payload; retrying will not help."""


def parse_envelope(raw: bytes | str) -> EventEnvelope:
    try:
        return EventEnvelope.model_validate_json(raw)
    except ValidationError as e:
        raise InvalidEventError(f"invalid event envelope: {e.error_count()} error(s)") from e


def parse_feedback(envelope: EventEnvelope) -> FeedbackRecorded:
    if envelope.type != FEEDBACK_RECORDED:
        raise InvalidEventError(f"expected {FEEDBACK_RECORDED}, got {envelope.type}")
    try:
        return FeedbackRecorded.model_validate(envelope.data)
    except ValidationError as e:
        raise InvalidEventError(f"invalid {FEEDBACK_RECORDED} payload: {e.error_count()} error(s)") from e
