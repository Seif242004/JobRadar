"""Kafka consumer for ``jobradar.feedback.v1`` (group ``ranker-service``).

Delivery semantics match the Java services (docs/v2/05-events.md): at-least-once, offsets
committed only after a record is handled, three retries with exponential backoff for transient
failures, then the record goes to ``<topic>.dlt`` so one poison message cannot block the partition.
"""

from __future__ import annotations

import logging
import threading
import time
from collections.abc import Callable
from typing import Any, Protocol

from jobradar_ranker.application.events import InvalidEventError, parse_envelope
from jobradar_ranker.application.feedback_ingestor import FeedbackIngestor
from jobradar_ranker.application.ports import TransientError
from jobradar_ranker.observability import FEEDBACK_EVENTS

log = logging.getLogger(__name__)


class DeadLetterPublisher(Protocol):
    def publish(self, key: bytes | None, value: bytes, reason: str) -> None: ...


class RecordProcessor:
    """Handles one record's bytes: parse, ingest, retry, dead-letter. Kafka-agnostic, so testable."""

    def __init__(
        self,
        ingestor: FeedbackIngestor,
        dead_letters: DeadLetterPublisher,
        retries: int = 3,
        backoff_seconds: float = 1.0,
        sleep: Callable[[float], None] = time.sleep,
    ) -> None:
        self._ingestor = ingestor
        self._dead_letters = dead_letters
        self._retries = retries
        self._backoff = backoff_seconds
        self._sleep = sleep

    def process(self, key: bytes | None, value: bytes) -> str:
        try:
            envelope = parse_envelope(value)
        except InvalidEventError as e:
            return self._dead_letter(key, value, str(e))

        for attempt in range(self._retries + 1):
            try:
                outcome = self._ingestor.handle(envelope).value
                FEEDBACK_EVENTS.labels(outcome).inc()
                return outcome
            except InvalidEventError as e:
                return self._dead_letter(key, value, str(e))
            except TransientError as e:
                if attempt == self._retries:
                    return self._dead_letter(key, value, f"gave up after {self._retries} retries: {e}")
                delay = self._backoff * 2**attempt
                log.warning(
                    "transient failure on event %s (%s); retrying in %.1fs", envelope.event_id, e, delay
                )
                self._sleep(delay)
        raise AssertionError("unreachable")

    def _dead_letter(self, key: bytes | None, value: bytes, reason: str) -> str:
        log.error("sending record to dead-letter topic: %s", reason)
        self._dead_letters.publish(key, value, reason)
        FEEDBACK_EVENTS.labels("dead_lettered").inc()
        return "dead_lettered"


class KafkaDeadLetterPublisher:
    def __init__(self, producer: Any, topic: str) -> None:
        self._producer = producer
        self._topic = topic

    def publish(self, key: bytes | None, value: bytes, reason: str) -> None:
        self._producer.produce(
            self._topic, key=key, value=value, headers={"x-exception-message": reason[:1000]}
        )
        self._producer.flush(10)


class FeedbackConsumer:
    """Polls Kafka on a daemon thread; ``stop()`` closes the consumer cleanly (leaves the group)."""

    def __init__(self, bootstrap_servers: str, topic: str, group_id: str, ingestor: FeedbackIngestor) -> None:
        from confluent_kafka import Consumer, Producer  # lazy: tests never touch librdkafka

        self._topic = topic
        self._consumer = Consumer(
            {
                "bootstrap.servers": bootstrap_servers,
                "group.id": group_id,
                "auto.offset.reset": "earliest",
                "enable.auto.commit": False,
                "client.id": "ranker-service",
            }
        )
        self._producer = Producer({"bootstrap.servers": bootstrap_servers, "enable.idempotence": True})
        self._processor = RecordProcessor(ingestor, KafkaDeadLetterPublisher(self._producer, f"{topic}.dlt"))
        self._stopping = threading.Event()
        self._thread = threading.Thread(target=self._run, name="feedback-consumer", daemon=True)

    def start(self) -> None:
        self._consumer.subscribe([self._topic])
        self._thread.start()
        log.info("consuming %s", self._topic)

    def stop(self) -> None:
        self._stopping.set()
        self._thread.join(timeout=15)
        self._consumer.close()
        self._producer.flush(5)

    def _run(self) -> None:
        from confluent_kafka import TopicPartition

        while not self._stopping.is_set():
            msg = self._consumer.poll(1.0)
            if msg is None:
                continue
            if msg.error():
                log.warning("kafka error: %s", msg.error())
                continue
            try:
                self._processor.process(msg.key(), msg.value() or b"")
                self._consumer.commit(message=msg, asynchronous=False)
            except Exception:
                # Unexpected failure (e.g. database down): do not commit; rewind to this record
                # and back off, so it is handled again instead of silently skipped.
                log.exception("unexpected error handling record at offset %s", msg.offset())
                topic, partition, offset = msg.topic(), msg.partition(), msg.offset()
                if topic is not None and partition is not None and offset is not None:
                    self._consumer.seek(TopicPartition(topic, partition, offset))
                self._stopping.wait(5.0)
