"""Shared fixtures: synthetic feedback, a local RSA key + JWKS, and isolated settings.

Nothing here touches the network: identity's JWKS is served from memory, matching-service is a fake
FeatureSource, Kafka is bypassed through the Kafka-agnostic RecordProcessor.
"""

from __future__ import annotations

import json
import random
import time
import uuid
from collections.abc import Callable
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Any
from uuid import UUID

import jwt
import pytest
from cryptography.hazmat.primitives.asymmetric import rsa

from jobradar_ranker.application.ports import TransientError
from jobradar_ranker.config import Settings
from jobradar_ranker.domain.features import FeatureVector
from jobradar_ranker.domain.feedback import FeedbackKind, FeedbackSample

ISSUER = "https://jobradar.test"
KID = "test-key-1"


# --- Synthetic data ---------------------------------------------------------------------------


def synthetic_samples(
    users: int = 4,
    days: int = 12,
    per_day: int = 8,
    seed: int = 7,
    start: datetime = datetime(2026, 11, 1, 9, tzinfo=UTC),
    user_ids: list[UUID] | None = None,
) -> list[FeedbackSample]:
    """Feedback where users apply to/save postings with high embeddingFit and skip/hide the rest.

    The label depends mostly on embeddingFit (plus noise and a bit of title match), so a model that
    learns anything useful must rank by it.
    """
    rng = random.Random(seed)
    ids = user_ids or [uuid.UUID(int=rng.getrandbits(128)) for _ in range(users)]
    samples: list[FeedbackSample] = []
    for user in ids:
        for day in range(days):
            for i in range(per_day):
                fit = rng.uniform(0.0, 1.0)
                title = rng.uniform(0.0, 1.0)
                utility = 0.8 * fit + 0.2 * title + rng.gauss(0.0, 0.08)
                if utility > 0.62:
                    kind = FeedbackKind.APPLIED if utility > 0.75 else FeedbackKind.SAVED
                else:
                    kind = FeedbackKind.SKIPPED if rng.random() < 0.7 else FeedbackKind.HIDDEN
                samples.append(
                    FeedbackSample(
                        event_id=uuid.UUID(int=rng.getrandbits(128)),
                        user_id=user,
                        posting_id=uuid.UUID(int=rng.getrandbits(128)),
                        kind=kind,
                        features=FeatureVector(
                            embedding_fit=fit,
                            best_bullet_similarity=rng.uniform(0.0, 1.0),
                            title_role_match=title,
                            level_match=rng.choice([0.0, 1.0]),
                            location_match=rng.choice([0.0, 1.0]),
                            watchlisted=0.0,
                            source_prior=rng.uniform(0.5, 1.0),
                            age_hours=rng.uniform(0, 500),
                            description_length=rng.uniform(500, 6000),
                            llm_fit=rng.uniform(0, 1) if rng.random() < 0.3 else None,
                        ),
                        created_at=start + timedelta(days=day, minutes=i * 7),
                    )
                )
    return samples


# --- Fakes ------------------------------------------------------------------------------------


class FakeFeatureSource:
    def __init__(self, vector: FeatureVector | None = None, failures: int = 0, missing: bool = False) -> None:
        self.vector = vector if vector is not None else FeatureVector(embedding_fit=0.7, title_role_match=1.0)
        self.failures = failures
        self.missing = missing
        self.calls = 0

    def features_for(self, user_id: UUID, posting_id: UUID) -> FeatureVector | None:
        self.calls += 1
        if self.failures > 0:
            self.failures -= 1
            raise TransientError("matching-service unavailable")
        return None if self.missing else self.vector


def envelope_json(
    *,
    event_id: UUID | None = None,
    user_id: UUID | None = None,
    posting_id: UUID | None = None,
    kind: str = "APPLIED",
    event_type: str = "feedback.recorded",
    occurred_at: str = "2026-12-16T00:01:12Z",
) -> bytes:
    """A message exactly as matching-service publishes it (EventEnvelope<FeedbackRecorded>)."""
    user = user_id or uuid.uuid4()
    return json.dumps(
        {
            "eventId": str(event_id or uuid.uuid4()),
            "type": event_type,
            "version": 1,
            "occurredAt": occurred_at,
            "source": "matching-service",
            "subject": str(user),
            "data": {
                "userId": str(user),
                "postingId": str(posting_id or uuid.uuid4()),
                "kind": kind,
                "fitScore": 0.81,
            },
            "someFutureField": "ignored",
        }
    ).encode()


# --- Keys and tokens --------------------------------------------------------------------------


@pytest.fixture(scope="session")
def rsa_key() -> rsa.RSAPrivateKey:
    return rsa.generate_private_key(public_exponent=65537, key_size=2048)


@pytest.fixture(scope="session")
def jwks(rsa_key: rsa.RSAPrivateKey) -> dict[str, Any]:
    jwk = json.loads(jwt.algorithms.RSAAlgorithm.to_jwk(rsa_key.public_key()))
    jwk.update({"kid": KID, "use": "sig", "alg": "RS256"})
    return {"keys": [jwk]}


TokenFactory = Callable[..., str]


@pytest.fixture(scope="session")
def make_token(rsa_key: rsa.RSAPrivateKey) -> TokenFactory:
    def factory(
        scope: str = "internal",
        issuer: str = ISSUER,
        expires_in: int = 300,
        key: rsa.RSAPrivateKey | None = None,
        kid: str = KID,
    ) -> str:
        now = int(time.time())
        claims = {
            "sub": "matching-service",
            "iss": issuer,
            "iat": now,
            "exp": now + expires_in,
            "scope": scope,
        }
        return jwt.encode(claims, key or rsa_key, algorithm="RS256", headers={"kid": kid})

    return factory


@pytest.fixture
def settings(tmp_path: Path) -> Settings:
    return Settings(
        DATABASE_URL=f"sqlite:///{tmp_path / 'ranker.db'}",
        MODEL_DIR=tmp_path / "models",
        JWT_ISSUER=ISSUER,
        RANKER_AUTH_DISABLED=False,
        RANKER_CONSUMER_ENABLED=False,
        RANKER_RETRAIN_ENABLED=False,
        RANKER_MIN_GLOBAL_PAIRS=20,
    )
