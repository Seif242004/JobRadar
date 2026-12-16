from __future__ import annotations

import uuid
from pathlib import Path

import pytest

pytest.importorskip("torch", reason="PyTorch is not installed")

from conftest import synthetic_samples
from jobradar_ranker.application.model_registry import ModelRegistry
from jobradar_ranker.application.ports import RunScope, RunStatus, TrainingRun
from jobradar_ranker.application.scoring import ScoringService
from jobradar_ranker.application.training_service import TrainingService
from jobradar_ranker.domain.features import FeatureVector
from jobradar_ranker.domain.feedback import FeedbackSample
from jobradar_ranker.infra.db import make_engine, migrate
from jobradar_ranker.infra.model_store import ModelStore
from jobradar_ranker.infra.repositories import SqlFeedbackRepository, SqlTrainingRunRepository
from jobradar_ranker.ml.training import TrainConfig


class Fixture:
    def __init__(self, tmp_path: Path) -> None:
        engine = make_engine(f"sqlite:///{tmp_path / 'ranker.db'}")
        migrate(engine)
        self.feedback = SqlFeedbackRepository(engine)
        self.runs = SqlTrainingRunRepository(engine)
        self.store = ModelStore(tmp_path / "models")
        self.registry = ModelRegistry(self.runs, self.store)
        self.training = TrainingService(
            self.feedback,
            self.runs,
            self.store,
            self.registry,
            TrainConfig(max_epochs=40, patience=8, seed=5),
            min_user_events=30,
        )
        self.scoring = ScoringService(self.registry)

    def load(self, samples: list[FeedbackSample]) -> None:
        for s in samples:
            self.feedback.add(s)

    def train(self, user_id: uuid.UUID | None = None) -> TrainingRun:
        _, future = self.training.submit(user_id)
        run = future.result(timeout=120)
        assert run is not None
        return run


@pytest.fixture
def fx(tmp_path: Path) -> Fixture:
    return Fixture(tmp_path)


def test_without_any_model_scoring_falls_back_to_the_heuristic(fx: Fixture) -> None:
    result = fx.scoring.score(None, [FeatureVector(embedding_fit=0.9), FeatureVector(embedding_fit=0.1)])
    assert result.model == "heuristic-v1"
    assert result.scores[0] > result.scores[1]


def test_global_training_records_a_run_and_serves_the_new_model(fx: Fixture) -> None:
    fx.load(synthetic_samples(users=3, days=10))

    run = fx.train()

    assert run.status is RunStatus.SUCCEEDED
    assert run.scope is RunScope.GLOBAL
    assert run.model_version == "global-v1"
    assert run.samples == 240
    assert run.pairs > 0
    assert run.finished_at is not None
    assert run.metrics["pairwiseAccuracy"] > 0.7
    assert (fx.store._dir / "global-v1.pt").exists()
    assert fx.scoring.score(uuid.uuid4(), [FeatureVector()]).model == "global-v1"


def test_versions_increase_with_each_successful_run(fx: Fixture) -> None:
    fx.load(synthetic_samples(users=2, days=10))
    fx.train()
    assert fx.train().model_version == "global-v2"


def test_too_little_data_is_skipped_not_failed(fx: Fixture) -> None:
    fx.load(synthetic_samples(users=1, days=1, per_day=4))
    run = fx.train()
    assert run.status is RunStatus.SKIPPED
    assert "pairs" in run.metrics["reason"]
    assert fx.scoring.score(None, [FeatureVector()]).model == "heuristic-v1"


def test_user_below_threshold_keeps_the_global_model(fx: Fixture) -> None:
    newcomer = uuid.uuid4()
    fx.load(synthetic_samples(users=3, days=10))
    fx.load(synthetic_samples(days=2, per_day=8, user_ids=[newcomer], seed=3))  # 16 events < 30
    fx.train()

    run = fx.train(newcomer)

    assert run.status is RunStatus.SKIPPED
    assert "30" in run.metrics["reason"]
    assert fx.scoring.score(newcomer, [FeatureVector()]).model == "global-v1"


def test_user_with_enough_feedback_gets_a_fine_tuned_model(fx: Fixture) -> None:
    regular = uuid.uuid4()
    fx.load(synthetic_samples(users=3, days=10))
    fx.load(synthetic_samples(days=8, per_day=8, user_ids=[regular], seed=4))  # 64 events
    fx.train()

    run = fx.train(regular)

    assert run.status is RunStatus.SUCCEEDED
    assert run.model_version == f"user-{regular}-v1"
    assert run.metrics["fineTuned"] is True
    assert run.metrics["baseModel"] == "global-v1"
    assert fx.scoring.score(regular, [FeatureVector()]).model == f"user-{regular}-v1"
    assert fx.scoring.score(uuid.uuid4(), [FeatureVector()]).model == "global-v1"


def test_nightly_retrain_queues_global_then_every_eligible_user(fx: Fixture) -> None:
    regular, newcomer = uuid.uuid4(), uuid.uuid4()
    fx.load(synthetic_samples(days=5, per_day=8, user_ids=[regular], seed=1))  # 40 events
    fx.load(synthetic_samples(days=1, per_day=8, user_ids=[newcomer], seed=2))  # 8 events

    run_ids = fx.training.retrain_all()
    fx.training._executor.submit(lambda: None).result(timeout=120)  # drain the single worker

    runs = [fx.runs.get(r) for r in run_ids]
    assert [(r.scope, r.user_id) for r in runs if r] == [(RunScope.GLOBAL, None), (RunScope.USER, regular)]
    assert all(r and r.status in (RunStatus.SUCCEEDED, RunStatus.SKIPPED) for r in runs)


def test_a_crash_inside_training_is_recorded_as_failed(fx: Fixture, monkeypatch: pytest.MonkeyPatch) -> None:
    fx.load(synthetic_samples(users=2, days=6))

    def boom(*_: object) -> None:
        raise RuntimeError("disk full")

    monkeypatch.setattr(fx.store, "save", boom)
    run = fx.train()
    assert run.status is RunStatus.FAILED
    assert run.metrics == {"error": "RuntimeError", "message": "disk full"}
