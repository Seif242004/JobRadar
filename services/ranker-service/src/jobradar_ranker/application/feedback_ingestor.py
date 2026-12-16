"""Turns ``feedback.recorded`` events into stored training samples."""

from __future__ import annotations

import logging
from datetime import UTC
from enum import StrEnum

from jobradar_ranker.application.events import FEEDBACK_RECORDED, EventEnvelope, parse_feedback
from jobradar_ranker.application.ports import FeatureSource, FeedbackRepository
from jobradar_ranker.domain.feedback import FeedbackSample

log = logging.getLogger(__name__)


class IngestOutcome(StrEnum):
    STORED = "stored"
    DUPLICATE = "duplicate"
    IGNORED = "ignored"  # another event type on the topic
    NO_MATCH = "no_match"  # matching-service has no stored vector for the pair


class FeedbackIngestor:
    """Idempotent by ``eventId``: Kafka delivers at least once, so a redelivery must be a no-op.

    The duplicate check runs *before* the HTTP call to matching-service (cheap path for
    redeliveries); the primary key on ``event_id`` is the real guarantee if two consumers race.
    """

    def __init__(self, repository: FeedbackRepository, features: FeatureSource) -> None:
        self._repository = repository
        self._features = features

    def handle(self, envelope: EventEnvelope) -> IngestOutcome:
        if envelope.type != FEEDBACK_RECORDED:
            return IngestOutcome.IGNORED
        if self._repository.exists(envelope.event_id):
            return IngestOutcome.DUPLICATE
        event = parse_feedback(envelope)
        # Raises TransientError on timeouts / 5xx so the consumer retries the record.
        vector = self._features.features_for(event.user_id, event.posting_id)
        if vector is None:
            log.warning(
                "no stored features for user=%s posting=%s; skipping", event.user_id, event.posting_id
            )
            return IngestOutcome.NO_MATCH
        occurred = envelope.occurred_at
        sample = FeedbackSample(
            event_id=envelope.event_id,
            user_id=event.user_id,
            posting_id=event.posting_id,
            kind=event.kind,
            features=vector,
            # When the user acted, not when we consumed it: pairs are built per day of action.
            created_at=occurred if occurred.tzinfo else occurred.replace(tzinfo=UTC),
        )
        return IngestOutcome.STORED if self._repository.add(sample) else IngestOutcome.DUPLICATE
