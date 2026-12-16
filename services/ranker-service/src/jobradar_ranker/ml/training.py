"""Deterministic RankNet training with a held-out split and early stopping.

RankNet in one paragraph: the network outputs a logit ``s`` per posting. For a pair where the user
preferred ``i`` over ``j``, the model's probability that ``i`` ranks above ``j`` is
``sigmoid(s_i - s_j)``, and the loss is the cross-entropy against "yes, i wins", which simplifies to
``softplus(-(s_i - s_j)) = log(1 + exp(s_j - s_i))``. Minimising it pushes winners' scores up and
losers' down only *relative to each other*, which is exactly what a feed ordering needs.
"""

from __future__ import annotations

import copy
import math
import random
from collections.abc import Sequence
from dataclasses import dataclass, field
from typing import Any

import torch
from torch.nn import functional as F  # noqa: N812 - conventional alias

from jobradar_ranker.domain.feedback import FeedbackSample, GroupKey, Pair, build_pairs, group_samples
from jobradar_ranker.domain.heuristic import heuristic_score
from jobradar_ranker.domain.metrics import mean_ndcg_at_k, pairwise_accuracy
from jobradar_ranker.ml.model import RankerMLP, score, to_tensor


class NotEnoughDataError(Exception):
    """Too few preference pairs to train a meaningful model."""


@dataclass(frozen=True, slots=True)
class TrainConfig:
    hidden: int = 32
    dropout: float = 0.1
    learning_rate: float = 1e-2
    weight_decay: float = 1e-4
    max_epochs: int = 200
    patience: int = 15
    batch_size: int = 256
    val_fraction: float = 0.2
    min_val_groups: int = 3
    max_pairs_per_group: int = 200
    window_hours: int = 24
    min_pairs: int = 20
    seed: int = 42

    def for_fine_tuning(self) -> TrainConfig:
        """A per-user fine-tune starts from the global weights: smaller steps, fewer epochs."""
        return TrainConfig(
            hidden=self.hidden,
            dropout=self.dropout,
            learning_rate=self.learning_rate / 5,
            weight_decay=self.weight_decay * 10,  # stay close to the global solution
            max_epochs=min(self.max_epochs, 80),
            patience=min(self.patience, 10),
            batch_size=self.batch_size,
            val_fraction=self.val_fraction,
            min_val_groups=2,
            max_pairs_per_group=self.max_pairs_per_group,
            window_hours=self.window_hours,
            min_pairs=min(self.min_pairs, 10),
            seed=self.seed,
        )


@dataclass(slots=True)
class TrainResult:
    model: RankerMLP
    samples: int
    pairs: int
    metrics: dict[str, Any]
    train_loss_history: list[float] = field(default_factory=list)


def _split_groups(
    keys: list[GroupKey], cfg: TrainConfig, rng: random.Random
) -> tuple[set[GroupKey], set[GroupKey]]:
    """Splits whole (user, day) groups, never pairs, so no posting appears on both sides."""
    ordered = sorted(keys, key=lambda k: (str(k[0]), k[1]))
    rng.shuffle(ordered)
    n_val = math.ceil(len(ordered) * cfg.val_fraction)
    if n_val < cfg.min_val_groups or len(ordered) - n_val < 1:
        return set(ordered), set()
    return set(ordered[n_val:]), set(ordered[:n_val])


class _PairTensors:
    """Feature matrix of the distinct samples plus (winner, loser) row indices."""

    def __init__(self, pairs: Sequence[Pair]) -> None:
        index: dict[Any, int] = {}
        rows: list[FeedbackSample] = []
        winners: list[int] = []
        losers: list[int] = []
        for pair in pairs:
            for sample, bucket in ((pair.winner, winners), (pair.loser, losers)):
                if sample.event_id not in index:
                    index[sample.event_id] = len(rows)
                    rows.append(sample)
                bucket.append(index[sample.event_id])
        self.x = to_tensor([s.features for s in rows])
        self.winners = torch.tensor(winners, dtype=torch.long)
        self.losers = torch.tensor(losers, dtype=torch.long)

    def __len__(self) -> int:
        return len(self.winners)


def ranknet_loss(winner_logits: torch.Tensor, loser_logits: torch.Tensor) -> torch.Tensor:
    """Mean of ``softplus(-(s_w - s_l))``: BCE-with-logits on the score difference, target 1."""
    return F.softplus(-(winner_logits - loser_logits)).mean()


def _pair_loss(model: RankerMLP, data: _PairTensors) -> float:
    model.eval()
    with torch.no_grad():
        logits = model(data.x)
        return float(ranknet_loss(logits[data.winners], logits[data.losers]))


def _evaluate(
    model: RankerMLP, pairs: Sequence[Pair], groups: dict[GroupKey, list[FeedbackSample]]
) -> dict[str, float]:
    """Model vs heuristic on the same pairs and lists, so the gain over the baseline is explicit."""
    model_scores = {s.event_id: v for s, v in _score_samples(model, groups)}
    heuristic = {s.event_id: heuristic_score(s.features) for g in groups.values() for s in g}

    def lists(scores: dict[Any, float]) -> list[tuple[list[float], list[int]]]:
        return [([scores[s.event_id] for s in g], [s.kind.relevance for s in g]) for g in groups.values()]

    return {
        "pairwiseAccuracy": pairwise_accuracy(
            [(model_scores[p.winner.event_id], model_scores[p.loser.event_id]) for p in pairs]
        ),
        "ndcgAt10": mean_ndcg_at_k(lists(model_scores), k=10),
        "baselinePairwiseAccuracy": pairwise_accuracy(
            [(heuristic[p.winner.event_id], heuristic[p.loser.event_id]) for p in pairs]
        ),
        "baselineNdcgAt10": mean_ndcg_at_k(lists(heuristic), k=10),
    }


def _score_samples(
    model: RankerMLP, groups: dict[GroupKey, list[FeedbackSample]]
) -> list[tuple[FeedbackSample, float]]:
    flat = [s for g in groups.values() for s in g]
    return list(zip(flat, score(model, [s.features for s in flat]), strict=True))


def train_ranker(
    samples: Sequence[FeedbackSample],
    cfg: TrainConfig,
    init_state: dict[str, torch.Tensor] | None = None,
) -> TrainResult:
    """Trains a ranker on ``samples``; deterministic for a given ``cfg.seed`` and input.

    Raises ``NotEnoughDataError`` when fewer than ``cfg.min_pairs`` training pairs exist.
    """
    rng = random.Random(cfg.seed)
    groups = group_samples(samples, cfg.window_hours)
    train_keys, val_keys = _split_groups(list(groups), cfg, rng)
    train_pairs = [
        p for k in sorted(train_keys, key=str) for p in build_pairs(groups[k], cfg.max_pairs_per_group, rng)
    ]
    val_pairs = [
        p for k in sorted(val_keys, key=str) for p in build_pairs(groups[k], cfg.max_pairs_per_group, rng)
    ]
    if len(train_pairs) < cfg.min_pairs:
        raise NotEnoughDataError(f"{len(train_pairs)} training pairs, need at least {cfg.min_pairs}")

    # fork_rng keeps this run's seeding from leaking into (or being disturbed by) other threads.
    with torch.random.fork_rng(devices=[]):
        torch.manual_seed(cfg.seed)
        model = RankerMLP(hidden=cfg.hidden, dropout=cfg.dropout)
        if init_state is not None:
            model.load_state_dict(init_state)
        optimiser = torch.optim.Adam(model.parameters(), lr=cfg.learning_rate, weight_decay=cfg.weight_decay)
        generator = torch.Generator().manual_seed(cfg.seed)

        train = _PairTensors(train_pairs)
        # Without enough held-out groups (tiny datasets), early stopping watches the training loss.
        val = _PairTensors(val_pairs) if val_pairs else train
        best_loss, best_state, best_epoch, stale = math.inf, copy.deepcopy(model.state_dict()), 0, 0
        history: list[float] = []
        epochs_run = 0

        for epoch in range(1, cfg.max_epochs + 1):
            epochs_run = epoch
            model.train()
            order = torch.randperm(len(train), generator=generator)
            epoch_loss = 0.0
            for start in range(0, len(order), cfg.batch_size):
                batch = order[start : start + cfg.batch_size]
                loss = ranknet_loss(model(train.x[train.winners[batch]]), model(train.x[train.losers[batch]]))
                optimiser.zero_grad()
                loss.backward()  # type: ignore[no-untyped-call]
                optimiser.step()
                epoch_loss += loss.item() * len(batch)
            history.append(epoch_loss / len(train))

            val_loss = _pair_loss(model, val)
            if val_loss < best_loss - 1e-5:
                best_loss, best_state, best_epoch, stale = (
                    val_loss,
                    copy.deepcopy(model.state_dict()),
                    epoch,
                    0,
                )
            else:
                stale += 1
                if stale >= cfg.patience:
                    break

        model.load_state_dict(best_state)
        model.eval()

    eval_groups = {k: groups[k] for k in (val_keys or train_keys)}
    metrics: dict[str, Any] = {
        **_evaluate(model, val_pairs or train_pairs, eval_groups),
        "evaluatedOn": "validation" if val_pairs else "train",
        "trainPairs": len(train_pairs),
        "validationPairs": len(val_pairs),
        "groups": len(groups),
        "epochs": epochs_run,
        "bestEpoch": best_epoch,
        "bestValidationLoss": round(best_loss, 6),
        "finalTrainLoss": round(history[-1], 6),
        "fineTuned": init_state is not None,
        "seed": cfg.seed,
    }
    return TrainResult(
        model=model,
        samples=len(samples),
        pairs=len(train_pairs) + len(val_pairs),
        metrics=metrics,
        train_loss_history=history,
    )
