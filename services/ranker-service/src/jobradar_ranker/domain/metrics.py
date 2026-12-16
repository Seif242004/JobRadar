"""Offline ranking metrics, pure Python so they also evaluate the heuristic baseline."""

from __future__ import annotations

import math
from collections.abc import Sequence


def pairwise_accuracy(pair_scores: Sequence[tuple[float, float]]) -> float:
    """Share of (winner, loser) pairs the scorer orders correctly; ties count as half."""
    if not pair_scores:
        return 0.0
    correct = sum(1.0 if w > lo else 0.5 if w == lo else 0.0 for w, lo in pair_scores)
    return correct / len(pair_scores)


def ndcg_at_k(scores: Sequence[float], relevance: Sequence[int], k: int = 10) -> float:
    """NDCG@k for one ranked list: DCG of the scorer's order over DCG of the ideal order.

    Gain is ``2^rel - 1`` and the discount ``log2(rank + 1)``, the usual definition. A list with
    no relevant item has no meaningful NDCG; it returns 1.0 so it neither helps nor hurts averages
    that include it, but callers normally skip such lists.
    """
    if len(scores) != len(relevance):
        raise ValueError("scores and relevance must have the same length")
    ranked = [rel for _, rel in sorted(zip(scores, relevance, strict=True), key=lambda t: -t[0])]
    ideal = sorted(relevance, reverse=True)

    def dcg(rels: Sequence[int]) -> float:
        return float(sum((2**rel - 1) / math.log2(i + 2) for i, rel in enumerate(rels[:k])))

    best = dcg(ideal)
    return 1.0 if best == 0 else dcg(ranked) / best


def mean_ndcg_at_k(lists: Sequence[tuple[Sequence[float], Sequence[int]]], k: int = 10) -> float:
    """Average NDCG@k over the lists that contain at least one relevant item."""
    useful = [(s, r) for s, r in lists if any(r)]
    if not useful:
        return 0.0
    return sum(ndcg_at_k(s, r, k) for s, r in useful) / len(useful)
