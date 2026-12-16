"""Composition root: builds every component from Settings, in one place.

Nothing else constructs infrastructure, so tests swap a piece (the JWKS loader, the feature source)
by passing it here instead of patching modules.
"""

from __future__ import annotations

import logging
from dataclasses import dataclass, field
from typing import Any

import httpx
from sqlalchemy import Engine

from jobradar_ranker.api.auth import JwksLoader, JwtVerifier, http_jwks_loader
from jobradar_ranker.application.feedback_ingestor import FeedbackIngestor
from jobradar_ranker.application.model_registry import ModelRegistry
from jobradar_ranker.application.ports import FeatureSource
from jobradar_ranker.application.scoring import ScoringService
from jobradar_ranker.application.training_service import TrainingService
from jobradar_ranker.config import Settings
from jobradar_ranker.infra.db import make_engine, migrate
from jobradar_ranker.infra.matching_client import MatchingClient
from jobradar_ranker.infra.model_store import ModelStore, make_s3_client
from jobradar_ranker.infra.repositories import SqlFeedbackRepository, SqlTrainingRunRepository
from jobradar_ranker.infra.service_token import ServiceTokenProvider
from jobradar_ranker.ml.training import TrainConfig

log = logging.getLogger(__name__)


@dataclass
class Container:
    settings: Settings
    engine: Engine
    feedback: SqlFeedbackRepository
    runs: SqlTrainingRunRepository
    store: ModelStore
    registry: ModelRegistry
    scoring: ScoringService
    training: TrainingService
    ingestor: FeedbackIngestor
    verifier: JwtVerifier | None
    _closeables: list[Any] = field(default_factory=list)

    def close(self) -> None:
        self.training.shutdown()
        for c in self._closeables:
            c.close()
        self.engine.dispose()


def build_container(
    settings: Settings,
    *,
    jwks_loader: JwksLoader | None = None,
    feature_source: FeatureSource | None = None,
) -> Container:
    engine = make_engine(settings.database_url)
    migrate(engine)
    feedback = SqlFeedbackRepository(engine)
    runs = SqlTrainingRunRepository(engine)

    s3 = make_s3_client(settings.s3_endpoint) if settings.s3_bucket else None
    store = ModelStore(settings.model_dir, s3=s3, bucket=settings.s3_bucket, prefix=settings.s3_prefix)
    registry = ModelRegistry(runs, store)
    training = TrainingService(
        feedback,
        runs,
        store,
        registry,
        TrainConfig(seed=settings.seed, min_pairs=settings.min_global_pairs),
        settings.min_user_events,
    )

    closeables: list[Any] = []
    if feature_source is None:
        token_http = httpx.Client(timeout=5.0)
        matching_http = httpx.Client(base_url=settings.matching_base_url, timeout=5.0)
        closeables += [token_http, matching_http]
        tokens = ServiceTokenProvider(
            settings.service_token_uri, settings.service_client_id, settings.service_client_secret, token_http
        )
        feature_source = MatchingClient(matching_http, tokens)

    verifier = None
    if settings.auth_disabled:
        log.warning("RANKER_AUTH_DISABLED=true: every request is accepted without a token (local dev only)")
    else:
        verifier = JwtVerifier(
            jwks_loader or http_jwks_loader(settings.jwks_uri), settings.jwt_issuer, settings.required_scope
        )

    return Container(
        settings=settings,
        engine=engine,
        feedback=feedback,
        runs=runs,
        store=store,
        registry=registry,
        scoring=ScoringService(registry),
        training=training,
        ingestor=FeedbackIngestor(feedback, feature_source),
        verifier=verifier,
        _closeables=closeables,
    )
