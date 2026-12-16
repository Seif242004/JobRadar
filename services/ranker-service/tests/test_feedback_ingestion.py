"""Envelope parsing, idempotent ingestion and the consumer's retry / dead-letter policy."""

from __future__ import annotations

import uuid
from datetime import UTC, datetime
from pathlib import Path

import pytest

from conftest import FakeFeatureSource, envelope_json
from jobradar_ranker.application.events import (
    InvalidEventError,
    parse_envelope,
    parse_feedback,
)
from jobradar_ranker.application.feedback_ingestor import FeedbackIngestor, IngestOutcome
from jobradar_ranker.application.ports import TransientError
from jobradar_ranker.domain.feedback import FeedbackKind
from jobradar_ranker.infra.db import make_engine, migrate
from jobradar_ranker.infra.kafka_consumer import RecordProcessor
from jobradar_ranker.infra.repositories import SqlFeedbackRepository


@pytest.fixture
def repository(tmp_path: Path) -> SqlFeedbackRepository:
    engine = make_engine(f"sqlite:///{tmp_path / 'feedback.db'}")
    migrate(engine)
    return SqlFeedbackRepository(engine)


class RecordingDeadLetters:
    def __init__(self) -> None:
        self.records: list[tuple[bytes | None, bytes, str]] = []

    def publish(self, key: bytes | None, value: bytes, reason: str) -> None:
        self.records.append((key, value, reason))


# --- Envelope parsing -------------------------------------------------------------------------


def test_parses_the_java_envelope_shape_and_ignores_unknown_fields() -> None:
    event_id, user, posting = uuid.uuid4(), uuid.uuid4(), uuid.uuid4()
    envelope = parse_envelope(
        envelope_json(event_id=event_id, user_id=user, posting_id=posting, kind="SAVED")
    )
    assert envelope.event_id == event_id
    assert envelope.type == "feedback.recorded"
    assert envelope.occurred_at == datetime(2026, 12, 16, 0, 1, 12, tzinfo=UTC)
    feedback = parse_feedback(envelope)
    assert (feedback.user_id, feedback.posting_id, feedback.kind) == (user, posting, FeedbackKind.SAVED)
    assert feedback.fit_score == 0.81


@pytest.mark.parametrize(
    "raw", [b"not json", b"{}", b'{"eventId": "nope", "type": "x", "occurredAt": "now"}']
)
def test_rejects_malformed_envelopes(raw: bytes) -> None:
    with pytest.raises(InvalidEventError):
        parse_envelope(raw)


def test_rejects_an_unknown_feedback_kind() -> None:
    with pytest.raises(InvalidEventError, match="payload"):
        parse_feedback(parse_envelope(envelope_json(kind="LOVED")))


# --- Ingestion --------------------------------------------------------------------------------


def test_stores_a_sample_with_the_fetched_features(repository: SqlFeedbackRepository) -> None:
    source = FakeFeatureSource()
    user = uuid.uuid4()
    outcome = FeedbackIngestor(repository, source).handle(parse_envelope(envelope_json(user_id=user)))
    assert outcome is IngestOutcome.STORED
    (stored,) = repository.list_for_user(user)
    assert stored.kind is FeedbackKind.APPLIED
    assert stored.features == source.vector
    assert stored.created_at == datetime(2026, 12, 16, 0, 1, 12, tzinfo=UTC)  # when the user acted


def test_redelivered_event_is_a_no_op(repository: SqlFeedbackRepository) -> None:
    source = FakeFeatureSource()
    ingestor = FeedbackIngestor(repository, source)
    raw = envelope_json(event_id=uuid.uuid4())

    assert ingestor.handle(parse_envelope(raw)) is IngestOutcome.STORED
    assert ingestor.handle(parse_envelope(raw)) is IngestOutcome.DUPLICATE
    assert len(repository.list_all()) == 1
    assert source.calls == 1  # the duplicate check runs before the HTTP call


def test_insert_race_is_caught_by_the_primary_key(repository: SqlFeedbackRepository) -> None:
    envelope = parse_envelope(envelope_json())
    FeedbackIngestor(repository, FakeFeatureSource()).handle(envelope)
    (sample,) = repository.list_all()
    assert repository.add(sample) is False


def test_other_event_types_are_ignored(repository: SqlFeedbackRepository) -> None:
    source = FakeFeatureSource()
    outcome = FeedbackIngestor(repository, source).handle(
        parse_envelope(envelope_json(event_type="match.scored"))
    )
    assert outcome is IngestOutcome.IGNORED
    assert source.calls == 0


def test_missing_match_is_skipped(repository: SqlFeedbackRepository) -> None:
    ingestor = FeedbackIngestor(repository, FakeFeatureSource(missing=True))
    assert ingestor.handle(parse_envelope(envelope_json())) is IngestOutcome.NO_MATCH
    assert repository.list_all() == []


def test_transient_failures_propagate_to_the_consumer(repository: SqlFeedbackRepository) -> None:
    with pytest.raises(TransientError):
        FeedbackIngestor(repository, FakeFeatureSource(failures=1)).handle(parse_envelope(envelope_json()))


# --- Consumer policy --------------------------------------------------------------------------


def test_processor_retries_transient_failures_with_backoff(repository: SqlFeedbackRepository) -> None:
    sleeps: list[float] = []
    dead = RecordingDeadLetters()
    processor = RecordProcessor(
        FeedbackIngestor(repository, FakeFeatureSource(failures=2)), dead, sleep=sleeps.append
    )
    assert processor.process(b"key", envelope_json()) == "stored"
    assert sleeps == [1.0, 2.0]
    assert dead.records == []


def test_processor_dead_letters_after_three_retries(repository: SqlFeedbackRepository) -> None:
    dead = RecordingDeadLetters()
    processor = RecordProcessor(
        FeedbackIngestor(repository, FakeFeatureSource(failures=10)), dead, sleep=lambda _: None
    )
    raw = envelope_json()
    assert processor.process(b"key", raw) == "dead_lettered"
    assert dead.records[0][:2] == (b"key", raw)
    assert "3 retries" in dead.records[0][2]


def test_processor_dead_letters_poison_messages_without_retrying(repository: SqlFeedbackRepository) -> None:
    dead = RecordingDeadLetters()
    sleeps: list[float] = []
    processor = RecordProcessor(FeedbackIngestor(repository, FakeFeatureSource()), dead, sleep=sleeps.append)
    assert processor.process(None, b"{broken") == "dead_lettered"
    assert processor.process(None, envelope_json(kind="LOVED")) == "dead_lettered"
    assert len(dead.records) == 2
    assert sleeps == []
