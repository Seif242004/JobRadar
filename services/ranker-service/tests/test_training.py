from __future__ import annotations

import math
from datetime import UTC, datetime

import pytest

pytest.importorskip("torch", reason="PyTorch is not installed")

import torch

from conftest import synthetic_samples
from jobradar_ranker.domain.features import FeatureVector
from jobradar_ranker.ml.model import RankerMLP, deserialise, score, serialise
from jobradar_ranker.ml.training import (
    NotEnoughDataError,
    TrainConfig,
    ranknet_loss,
    train_ranker,
)

FAST = TrainConfig(max_epochs=60, patience=10, seed=11)


def test_ranknet_loss_is_log2_for_equal_scores_and_falls_as_winner_pulls_ahead() -> None:
    equal = ranknet_loss(torch.tensor([0.0]), torch.tensor([0.0]))
    ahead = ranknet_loss(torch.tensor([3.0]), torch.tensor([0.0]))
    behind = ranknet_loss(torch.tensor([0.0]), torch.tensor([3.0]))
    assert float(equal) == pytest.approx(math.log(2))
    assert float(ahead) < float(equal) < float(behind)


def test_training_loss_decreases_and_model_learns_embedding_fit() -> None:
    result = train_ranker(synthetic_samples(), FAST)

    history = result.train_loss_history
    assert history[-1] < history[0] * 0.8, history
    assert result.metrics["evaluatedOn"] == "validation"
    assert result.metrics["pairwiseAccuracy"] > 0.8
    assert 0.0 < result.metrics["ndcgAt10"] <= 1.0
    # the network ranks a strong fit above a weak one, all else equal
    strong, weak = score(result.model, [FeatureVector(embedding_fit=0.95), FeatureVector(embedding_fit=0.05)])
    assert strong > weak
    assert all(0.0 <= s <= 1.0 for s in (strong, weak))


def test_training_is_deterministic_for_a_seed() -> None:
    samples = synthetic_samples(users=2, days=8)
    a = train_ranker(samples, FAST)
    b = train_ranker(samples, FAST)
    assert a.metrics == b.metrics
    assert a.train_loss_history == b.train_loss_history
    for key, tensor in a.model.state_dict().items():
        assert torch.equal(tensor, b.model.state_dict()[key])


def test_early_stopping_ends_before_max_epochs_and_keeps_best_epoch() -> None:
    result = train_ranker(synthetic_samples(), TrainConfig(max_epochs=400, patience=5, seed=3))
    assert result.metrics["epochs"] < 400
    assert result.metrics["bestEpoch"] <= result.metrics["epochs"]


def test_metrics_include_the_heuristic_baseline_for_comparison() -> None:
    metrics = train_ranker(synthetic_samples(), FAST).metrics
    assert {"baselinePairwiseAccuracy", "baselineNdcgAt10", "trainPairs", "validationPairs"} <= metrics.keys()


def test_too_few_pairs_raises() -> None:
    with pytest.raises(NotEnoughDataError):
        train_ranker(synthetic_samples(users=1, days=1, per_day=3), TrainConfig(min_pairs=20))


def test_fine_tuning_starts_from_given_weights() -> None:
    base = train_ranker(synthetic_samples(), FAST)
    tuned = train_ranker(
        synthetic_samples(users=1, days=10, seed=99), FAST.for_fine_tuning(), base.model.state_dict()
    )
    assert tuned.metrics["fineTuned"] is True


def test_artifact_round_trip_scores_identically() -> None:
    model = train_ranker(synthetic_samples(users=2, days=6), FAST).model
    restored = deserialise(serialise(model, "global-v7", datetime(2026, 12, 16, tzinfo=UTC)))
    vectors = [FeatureVector(embedding_fit=f / 10, llm_fit=None if f % 2 else 0.5) for f in range(10)]
    assert restored.model_version == "global-v7"
    assert score(restored.model, vectors) == score(model, vectors)


def test_artifact_with_another_feature_spec_is_rejected(monkeypatch: pytest.MonkeyPatch) -> None:
    import jobradar_ranker.ml.model as model_module

    data = serialise(RankerMLP(), "global-v1", datetime.now(UTC))
    monkeypatch.setattr(model_module, "FEATURE_SPEC_VERSION", 2)
    with pytest.raises(ValueError, match="feature spec"):
        deserialise(data)


def test_scoring_an_empty_list() -> None:
    assert score(RankerMLP(), []) == []
