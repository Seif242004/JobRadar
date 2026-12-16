from __future__ import annotations

import random
import uuid
from datetime import UTC, datetime, timedelta

from jobradar_ranker.domain.features import FeatureVector
from jobradar_ranker.domain.feedback import FeedbackKind, FeedbackSample, build_pairs, group_samples

USER = uuid.uuid4()
DAY = datetime(2026, 12, 1, 8, tzinfo=UTC)


def sample(
    kind: FeedbackKind, at: datetime = DAY, user: uuid.UUID = USER, posting: uuid.UUID | None = None
) -> FeedbackSample:
    return FeedbackSample(uuid.uuid4(), user, posting or uuid.uuid4(), kind, FeatureVector(), at)


def test_only_positive_beats_negative_pairs_are_built() -> None:
    group = [sample(FeedbackKind.APPLIED), sample(FeedbackKind.SAVED), sample(FeedbackKind.SKIPPED)]
    pairs = build_pairs(group, max_pairs=100, rng=random.Random(1))
    assert len(pairs) == 2
    assert all(p.winner.kind.positive and not p.loser.kind.positive for p in pairs)


def test_a_group_with_only_one_kind_yields_no_pairs() -> None:
    assert (
        build_pairs([sample(FeedbackKind.SKIPPED), sample(FeedbackKind.HIDDEN)], 100, random.Random(1)) == []
    )


def test_pairs_are_capped_per_group_deterministically() -> None:
    group = [sample(FeedbackKind.APPLIED) for _ in range(10)] + [
        sample(FeedbackKind.SKIPPED) for _ in range(10)
    ]
    first = build_pairs(group, max_pairs=15, rng=random.Random(3))
    second = build_pairs(group, max_pairs=15, rng=random.Random(3))
    assert len(first) == 15
    assert [(p.winner.event_id, p.loser.event_id) for p in first] == [
        (p.winner.event_id, p.loser.event_id) for p in second
    ]


def test_groups_split_by_user_and_day_window() -> None:
    other_user = uuid.uuid4()
    samples = [
        sample(FeedbackKind.APPLIED, DAY),
        sample(FeedbackKind.SKIPPED, DAY + timedelta(hours=3)),
        sample(FeedbackKind.SKIPPED, DAY + timedelta(days=1)),
        sample(FeedbackKind.SKIPPED, DAY, user=other_user),
    ]
    groups = group_samples(samples)
    assert sorted(len(g) for g in groups.values()) == [1, 1, 2]


def test_latest_feedback_for_a_posting_wins_within_a_group() -> None:
    posting = uuid.uuid4()
    saved = sample(FeedbackKind.SAVED, DAY, posting=posting)
    hidden_later = sample(FeedbackKind.HIDDEN, DAY + timedelta(hours=1), posting=posting)
    (group,) = group_samples([hidden_later, saved]).values()
    assert [s.kind for s in group] == [FeedbackKind.HIDDEN]


def test_relevance_grades() -> None:
    assert FeedbackKind.APPLIED.relevance > FeedbackKind.SAVED.relevance > FeedbackKind.SKIPPED.relevance
    assert FeedbackKind.HIDDEN.relevance == 0
