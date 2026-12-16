"""Feedback samples and the pairwise training data built from them.

RankNet learns from *preferences*, not absolute labels: "on the same day, this user applied to A
and skipped B" says A should score above B. Comparing only within one user and one day window
controls for everything that is constant there (the user's taste, how many postings were on the
feed, their mood that day), which absolute click labels cannot do.
"""

from __future__ import annotations

import random
from collections import defaultdict
from collections.abc import Iterable, Sequence
from dataclasses import dataclass
from datetime import datetime
from enum import StrEnum
from uuid import UUID

from jobradar_ranker.domain.features import FeatureVector


class FeedbackKind(StrEnum):
    APPLIED = "APPLIED"
    SAVED = "SAVED"
    SKIPPED = "SKIPPED"
    HIDDEN = "HIDDEN"

    @property
    def positive(self) -> bool:
        return self in (FeedbackKind.APPLIED, FeedbackKind.SAVED)

    @property
    def relevance(self) -> int:
        """Graded relevance for NDCG: applying is a stronger signal than saving."""
        return {FeedbackKind.APPLIED: 2, FeedbackKind.SAVED: 1}.get(self, 0)


@dataclass(frozen=True, slots=True)
class FeedbackSample:
    event_id: UUID
    user_id: UUID
    posting_id: UUID
    kind: FeedbackKind
    features: FeatureVector
    created_at: datetime


GroupKey = tuple[UUID, int]


def group_key(sample: FeedbackSample, window_hours: int = 24) -> GroupKey:
    """(user, day window) — the unit inside which postings are compared."""
    return sample.user_id, int(sample.created_at.timestamp() // (window_hours * 3600))


def group_samples(
    samples: Iterable[FeedbackSample], window_hours: int = 24
) -> dict[GroupKey, list[FeedbackSample]]:
    """Groups samples by (user, window); the latest feedback per posting wins inside a group."""
    latest: dict[tuple[GroupKey, UUID], FeedbackSample] = {}
    for s in sorted(samples, key=lambda s: s.created_at):
        latest[(group_key(s, window_hours), s.posting_id)] = s
    groups: dict[GroupKey, list[FeedbackSample]] = defaultdict(list)
    for (key, _), s in latest.items():
        groups[key].append(s)
    return dict(groups)


@dataclass(frozen=True, slots=True)
class Pair:
    """``winner`` should score higher than ``loser``."""

    winner: FeedbackSample
    loser: FeedbackSample


def build_pairs(group: Sequence[FeedbackSample], max_pairs: int, rng: random.Random) -> list[Pair]:
    """Every (positive, negative) combination in a group, down-sampled to ``max_pairs``.

    The cap stops one very active day from dominating the loss (pairs grow quadratically).
    Sampling uses the caller's seeded RNG, so a run is reproducible.
    """
    positives = sorted((s for s in group if s.kind.positive), key=lambda s: str(s.posting_id))
    negatives = sorted((s for s in group if not s.kind.positive), key=lambda s: str(s.posting_id))
    pairs = [Pair(p, n) for p in positives for n in negatives]
    if len(pairs) > max_pairs:
        pairs = rng.sample(pairs, max_pairs)
    return pairs
