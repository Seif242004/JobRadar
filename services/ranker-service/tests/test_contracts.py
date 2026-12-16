"""Contract tests against the other side's real wire format.

Each JSON file below is pinned by its producer's own test (matching-service's Java tests for the
match, the score request and the feedback event; this module for the score response), so a change on
either side fails a test instead of failing in production.
"""

from __future__ import annotations

import json
from collections.abc import Iterator
from pathlib import Path
from typing import Any
from uuid import UUID

import httpx
import pytest

from jobradar_ranker.api.schemas import ScoreRequest, ScoreResponse
from jobradar_ranker.application.events import parse_envelope, parse_feedback
from jobradar_ranker.domain.feedback import FeedbackKind
from jobradar_ranker.infra.matching_client import MatchingClient

SERVICES = Path(__file__).resolve().parents[2]
MATCHING = SERVICES / "matching-service" / "src" / "test" / "resources" / "contracts"
OWN = Path(__file__).resolve().parent / "contracts"

USER = UUID("0193e0a0-0000-7000-8000-000000000001")
POSTING = UUID("0190a5b2-0000-7000-8000-0000000000aa")


def read(path: Path) -> str:
    return path.read_text(encoding="utf-8")


class StaticTokens:
    def token(self) -> str:
        return "service-token"

    def invalidate(self) -> None:
        pass


def test_the_feature_vector_is_read_from_matchings_internal_match() -> None:
    seen: list[httpx.Request] = []

    def matching(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        return httpx.Response(200, text=read(MATCHING / "internal-match.json"))

    http = httpx.Client(base_url="http://matching", transport=httpx.MockTransport(matching))
    vector = MatchingClient(http, StaticTokens()).features_for(USER, POSTING)  # type: ignore[arg-type]

    assert seen[0].url.path == f"/internal/matches/{USER}/{POSTING}"
    assert seen[0].headers["Authorization"] == "Bearer service-token"
    assert vector is not None
    assert vector.embedding_fit == 0.9
    assert vector.best_bullet_similarity == 0.66
    assert vector.title_role_match == 1.0
    assert vector.source_prior == 0.8
    assert vector.age_hours == 1.5
    assert vector.description_length == 3200.0
    assert vector.llm_fit == 0.85


def test_matchings_feedback_event_is_parsed() -> None:
    envelope = parse_envelope(read(MATCHING / "feedback-recorded.json"))
    feedback = parse_feedback(envelope)

    assert envelope.type == "feedback.recorded"
    assert envelope.version == 1
    assert envelope.source == "matching-service"
    assert feedback.user_id == USER
    assert feedback.posting_id == POSTING
    assert feedback.kind is FeedbackKind.APPLIED
    assert feedback.fit_score == 83.33


def test_matchings_score_request_is_valid() -> None:
    request = ScoreRequest.model_validate_json(read(MATCHING / "score-request.json"))

    assert request.user_id == USER
    (item,) = request.items
    assert item.posting_id == POSTING
    assert item.features.embedding_fit == 0.9
    assert item.features.llm_fit is None


def test_the_score_response_fixture_is_what_the_schema_renders() -> None:
    fixture: dict[str, Any] = json.loads(read(OWN / "score-response.json"))

    rendered = ScoreResponse.model_validate(fixture).model_dump(by_alias=True, mode="json")

    assert rendered == fixture


# --- The real endpoint (needs the app, and with it PyTorch) -----------------------------------


@pytest.fixture
def api(settings: Any, jwks: dict[str, Any]) -> Iterator[Any]:
    pytest.importorskip("torch", reason="PyTorch is not installed")
    from fastapi.testclient import TestClient

    from conftest import FakeFeatureSource
    from jobradar_ranker.main import create_app

    app = create_app(settings, jwks_loader=lambda: jwks, feature_source=FakeFeatureSource())
    with TestClient(app) as c:
        yield c


def test_score_answers_matchings_request_in_the_fixtures_shape(api: Any, make_token: Any) -> None:
    response = api.post(
        "/score",
        content=read(MATCHING / "score-request.json"),
        headers={"Authorization": f"Bearer {make_token()}", "Content-Type": "application/json"},
    )

    assert response.status_code == 200
    body = response.json()
    fixture = json.loads(read(OWN / "score-response.json"))
    assert body.keys() == fixture.keys()
    assert body["model"] == fixture["model"]
    assert [s.keys() for s in body["scores"]] == [s.keys() for s in fixture["scores"]]
    assert [s["postingId"] for s in body["scores"]] == [s["postingId"] for s in fixture["scores"]]
    assert 0.0 <= body["scores"][0]["score"] <= 1.0
