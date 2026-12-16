"""FastAPI application factory and process entry point."""

from __future__ import annotations

import logging
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from typing import Any

from fastapi import FastAPI

from jobradar_ranker.api.auth import JwksLoader
from jobradar_ranker.api.routes import probes, secured
from jobradar_ranker.application.ports import FeatureSource
from jobradar_ranker.config import Settings, get_settings
from jobradar_ranker.wiring import build_container

log = logging.getLogger(__name__)


def create_app(
    settings: Settings | None = None,
    *,
    jwks_loader: JwksLoader | None = None,
    feature_source: FeatureSource | None = None,
) -> FastAPI:
    settings = settings or get_settings()

    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        container = build_container(settings, jwks_loader=jwks_loader, feature_source=feature_source)
        app.state.container = container
        background: list[Any] = []
        if settings.consumer_enabled:
            from jobradar_ranker.infra.kafka_consumer import FeedbackConsumer

            consumer = FeedbackConsumer(
                settings.kafka_bootstrap_servers,
                settings.feedback_topic,
                settings.consumer_group,
                container.ingestor,
            )
            consumer.start()
            background.append(consumer)
        if settings.retrain_enabled:
            from jobradar_ranker.infra.scheduler import RetrainScheduler

            scheduler = RetrainScheduler(settings.retrain_cron, container.training.retrain_all)
            scheduler.start()
            background.append(scheduler)
        try:
            yield
        finally:
            for component in reversed(background):
                component.stop()
            container.close()

    app = FastAPI(
        title="JobRadar ranker-service",
        version="2.0.0",
        description="Learned pairwise ranker for (user, posting) match features.",
        lifespan=lifespan,
    )
    app.include_router(probes)
    app.include_router(secured)
    return app


def run() -> None:
    import uvicorn

    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
    settings = get_settings()
    uvicorn.run(create_app(settings), host="0.0.0.0", port=settings.port, log_config=None)


if __name__ == "__main__":
    run()
