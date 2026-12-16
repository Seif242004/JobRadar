"""Training use cases: on-demand (POST /train) and the nightly retrain of every eligible scope."""

from __future__ import annotations

import logging
import time
from concurrent.futures import Future, ThreadPoolExecutor
from datetime import UTC, datetime
from typing import Any
from uuid import UUID

from jobradar_ranker.application.model_registry import ModelRegistry
from jobradar_ranker.application.ports import (
    ArtifactStore,
    FeedbackRepository,
    RunScope,
    RunStatus,
    TrainingRun,
    TrainingRunRepository,
)
from jobradar_ranker.ml.model import serialise
from jobradar_ranker.ml.training import NotEnoughDataError, TrainConfig, train_ranker
from jobradar_ranker.observability import (
    GLOBAL_MODEL_ACCURACY,
    GLOBAL_MODEL_NDCG,
    TRAINING_DURATION,
    TRAINING_RUNS,
)

log = logging.getLogger(__name__)


def model_version(scope: RunScope, user_id: UUID | None, n: int) -> str:
    return f"global-v{n}" if scope is RunScope.GLOBAL else f"user-{user_id}-v{n}"


class TrainingService:
    """Queues runs on a single worker thread.

    One worker because training is CPU-bound and the box is small: runs execute one after another
    instead of competing for cores with /score. The run row is created up front (status queued),
    so the caller gets an id to poll on GET /runs immediately.
    """

    def __init__(
        self,
        feedback: FeedbackRepository,
        runs: TrainingRunRepository,
        store: ArtifactStore,
        registry: ModelRegistry,
        config: TrainConfig,
        min_user_events: int,
    ) -> None:
        self._feedback = feedback
        self._runs = runs
        self._store = store
        self._registry = registry
        self._config = config
        self._min_user_events = min_user_events
        self._executor = ThreadPoolExecutor(max_workers=1, thread_name_prefix="ranker-train")

    def submit(self, user_id: UUID | None) -> tuple[TrainingRun, Future[TrainingRun | None]]:
        scope = RunScope.USER if user_id is not None else RunScope.GLOBAL
        run = self._runs.create(scope, user_id)
        return run, self._executor.submit(self.execute, run.id)

    def retrain_all(self) -> list[UUID]:
        """Nightly job: the global model first (user models fine-tune from it), then each eligible user."""
        run_ids = [self.submit(None)[0].id]
        for user_id in self._feedback.users_with_at_least(self._min_user_events):
            run_ids.append(self.submit(user_id)[0].id)
        log.info("nightly retrain queued %d run(s)", len(run_ids))
        return run_ids

    def shutdown(self) -> None:
        self._executor.shutdown(wait=False, cancel_futures=True)

    def execute(self, run_id: UUID) -> TrainingRun | None:
        run = self._runs.get(run_id)
        if run is None:
            return None
        self._runs.mark_running(run_id)
        started = time.perf_counter()
        status, samples, pairs, version = RunStatus.FAILED, 0, 0, None
        metrics: dict[str, Any] = {}
        try:
            status, samples, pairs, metrics, version = self._train(run)
        except Exception as e:  # a failed run is recorded, never crashes the worker
            log.exception("training run %s failed", run_id)
            metrics = {"error": type(e).__name__, "message": str(e)[:500]}
        finally:
            self._runs.finish(run_id, status, samples, pairs, metrics, version)
            TRAINING_RUNS.labels(run.scope.value, status.value).inc()
            TRAINING_DURATION.labels(run.scope.value).observe(time.perf_counter() - started)
        if status is RunStatus.SUCCEEDED:
            self._registry.invalidate()
            if run.scope is RunScope.GLOBAL:
                GLOBAL_MODEL_ACCURACY.set(float(metrics.get("pairwiseAccuracy", 0.0)))
                GLOBAL_MODEL_NDCG.set(float(metrics.get("ndcgAt10", 0.0)))
        return self._runs.get(run_id)

    def _train(self, run: TrainingRun) -> tuple[RunStatus, int, int, dict[str, Any], str | None]:
        config, init_state, base = self._config, None, None
        if run.scope is RunScope.GLOBAL:
            samples = self._feedback.list_all()
        else:
            assert run.user_id is not None
            samples = self._feedback.list_for_user(run.user_id)
            if len(samples) < self._min_user_events:
                reason = f"{len(samples)} feedback events, a personal model needs {self._min_user_events}"
                return RunStatus.SKIPPED, len(samples), 0, {"reason": reason}, None
            config = config.for_fine_tuning()
            base = self._registry.global_model()
            if base is not None:
                init_state = base.model.state_dict()

        try:
            result = train_ranker(samples, config, init_state)
        except NotEnoughDataError as e:
            return RunStatus.SKIPPED, len(samples), 0, {"reason": str(e)}, None

        version = model_version(
            run.scope, run.user_id, self._runs.count_succeeded(run.scope, run.user_id) + 1
        )
        trained_at = datetime.now(UTC)
        uri = self._store.save(version, serialise(result.model, version, trained_at))
        metrics = {**result.metrics, "artifact": uri}
        if base is not None:
            metrics["baseModel"] = base.model_version
        log.info(
            "trained %s on %d samples / %d pairs: %s", version, result.samples, result.pairs, result.metrics
        )
        return RunStatus.SUCCEEDED, result.samples, result.pairs, metrics, version
