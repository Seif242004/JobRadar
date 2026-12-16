from __future__ import annotations

import pytest

from jobradar_ranker.domain.features import FeatureVector
from jobradar_ranker.domain.heuristic import WEIGHTS, heuristic_score
from jobradar_ranker.domain.metrics import mean_ndcg_at_k, ndcg_at_k, pairwise_accuracy


def test_heuristic_weights_sum_to_one() -> None:
    assert sum(WEIGHTS.values()) == pytest.approx(1.0)


def test_heuristic_is_bounded() -> None:
    perfect = FeatureVector(1, 1, 1, 1, 1, 1, 1, 0, 3000, 1)
    worst = FeatureVector(-1, -1, 0, 0, 0, 0, 0, 10**6, 0, 0)
    assert heuristic_score(perfect) == pytest.approx(1.0)
    assert heuristic_score(worst) == pytest.approx(0.0)


def test_heuristic_increases_with_embedding_fit() -> None:
    scores = [heuristic_score(FeatureVector(embedding_fit=f)) for f in (0.1, 0.4, 0.9)]
    assert scores == sorted(scores)
    assert scores[0] < scores[2]


def test_missing_llm_fit_is_redistributed_not_counted_as_zero() -> None:
    base = FeatureVector(1, 1, 1, 1, 1, 1, 1, 0, 3000, None)
    assert heuristic_score(base) == pytest.approx(1.0)
    with_bad_llm = FeatureVector(1, 1, 1, 1, 1, 1, 1, 0, 3000, 0.0)
    assert heuristic_score(with_bad_llm) < heuristic_score(base)


def test_fresher_postings_score_higher() -> None:
    assert heuristic_score(FeatureVector(age_hours=1)) > heuristic_score(FeatureVector(age_hours=600))


def test_pairwise_accuracy_counts_ties_as_half() -> None:
    assert pairwise_accuracy([(0.9, 0.1), (0.2, 0.8), (0.5, 0.5)]) == pytest.approx(0.5)
    assert pairwise_accuracy([]) == 0.0


def test_ndcg_is_one_for_the_ideal_order_and_lower_otherwise() -> None:
    relevance = [2, 1, 0, 0]
    assert ndcg_at_k([0.9, 0.5, 0.2, 0.1], relevance) == pytest.approx(1.0)
    reversed_order = ndcg_at_k([0.1, 0.2, 0.5, 0.9], relevance)
    assert 0.0 < reversed_order < 1.0


def test_ndcg_known_value() -> None:
    # relevant item at rank 2 of 2: DCG = 1/log2(3), ideal = 1
    assert ndcg_at_k([0.1, 0.9], [1, 0]) == pytest.approx(1 / 1.584962500721156)


def test_ndcg_only_looks_at_the_top_k() -> None:
    scores = [float(-i) for i in range(12)]
    relevance = [0] * 11 + [1]
    assert ndcg_at_k(scores, relevance, k=10) == 0.0


def test_mean_ndcg_skips_lists_without_relevant_items() -> None:
    assert mean_ndcg_at_k([([0.9, 0.1], [1, 0]), ([0.5, 0.4], [0, 0])]) == pytest.approx(1.0)


def test_ndcg_rejects_mismatched_lengths() -> None:
    with pytest.raises(ValueError, match="same length"):
        ndcg_at_k([0.1], [1, 0])
