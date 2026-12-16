from __future__ import annotations

import math

import pytest

from jobradar_ranker.domain.features import (
    AGE_CAP,
    INPUT_DIM,
    MODEL_INPUTS,
    FeatureVector,
    normalise,
)


def test_vector_has_one_value_per_model_input() -> None:
    assert len(normalise(FeatureVector())) == INPUT_DIM == len(MODEL_INPUTS) == 11


def test_age_is_log_scaled_so_30_days_maps_to_one() -> None:
    age = MODEL_INPUTS.index("ageLog")
    assert normalise(FeatureVector(age_hours=0))[age] == 0.0
    assert normalise(FeatureVector(age_hours=720))[age] == pytest.approx(1.0)
    # log scale: the first day moves the value far more than a day a month later
    first_day = normalise(FeatureVector(age_hours=24))[age]
    month_later = normalise(FeatureVector(age_hours=744))[age] - normalise(FeatureVector(age_hours=720))[age]
    assert first_day > 10 * month_later


def test_age_is_capped_and_never_negative() -> None:
    age = MODEL_INPUTS.index("ageLog")
    assert normalise(FeatureVector(age_hours=10**9))[age] == AGE_CAP
    assert normalise(FeatureVector(age_hours=-5))[age] == 0.0


def test_description_length_is_log_scaled() -> None:
    length = MODEL_INPUTS.index("descriptionLengthLog")
    assert normalise(FeatureVector(description_length=10_000))[length] == pytest.approx(1.0)
    assert normalise(FeatureVector(description_length=3000))[length] == pytest.approx(
        math.log1p(3000) / math.log1p(10_000)
    )
    assert normalise(FeatureVector(description_length=10**8))[length] == 1.5


def test_missing_llm_fit_becomes_zero_plus_absent_indicator() -> None:
    x = normalise(FeatureVector(llm_fit=None))
    assert x[MODEL_INPUTS.index("llmFit")] == 0.0
    assert x[MODEL_INPUTS.index("llmFitPresent")] == 0.0


def test_present_llm_fit_keeps_value_and_sets_indicator() -> None:
    x = normalise(FeatureVector(llm_fit=0.0))
    assert x[MODEL_INPUTS.index("llmFit")] == 0.0
    assert x[MODEL_INPUTS.index("llmFitPresent")] == 1.0  # a real 0 is not "missing"


def test_values_are_clamped_to_their_ranges() -> None:
    x = normalise(FeatureVector(embedding_fit=3.0, best_bullet_similarity=-4.0, level_match=7.0, llm_fit=2.0))
    assert x[0] == 1.0
    assert x[1] == -1.0
    assert x[3] == 1.0
    assert x[MODEL_INPUTS.index("llmFit")] == 1.0


def test_nan_is_treated_as_the_lower_bound() -> None:
    x = normalise(FeatureVector(embedding_fit=float("nan"), llm_fit=float("nan")))
    assert x[0] == -1.0
    assert x[MODEL_INPUTS.index("llmFitPresent")] == 0.0


def test_from_wire_reads_camel_case_and_defaults_missing_keys() -> None:
    v = FeatureVector.from_wire({"embeddingFit": 0.8, "ageHours": 12, "llmFit": None, "watchlisted": True})
    assert v.embedding_fit == 0.8
    assert v.age_hours == 12.0
    assert v.title_role_match == 0.0
    assert v.llm_fit is None
    assert v.watchlisted == 0.0  # booleans are not numbers on this wire


def test_wire_round_trip() -> None:
    v = FeatureVector(0.1, 0.2, 0.3, 0.4, 0.5, 1.0, 0.7, 48.0, 2500.0, 0.9)
    assert FeatureVector.from_wire(v.to_wire()) == v
