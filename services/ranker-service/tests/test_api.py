"""HTTP layer end to end: auth on/off with a locally generated RSA key, /score, /train, /runs, probes."""

from __future__ import annotations

import time
import uuid
from collections.abc import Iterator
from typing import Any

import pytest

pytest.importorskip("torch", reason="PyTorch is not installed")

from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi.testclient import TestClient

from conftest import ISSUER, FakeFeatureSource, TokenFactory, synthetic_samples
from jobradar_ranker.config import Settings
from jobradar_ranker.main import create_app


@pytest.fixture
def client(settings: Settings, jwks: dict[str, Any]) -> Iterator[TestClient]:
    app = create_app(settings, jwks_loader=lambda: jwks, feature_source=FakeFeatureSource())
    with TestClient(app) as c:
        yield c


def auth(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"}


def score_body(user_id: uuid.UUID | None = None, fits: tuple[float, ...] = (0.9, 0.2)) -> dict[str, Any]:
    return {
        "userId": str(user_id) if user_id else None,
        "items": [
            {
                "postingId": str(uuid.uuid4()),
                "features": {
                    "embeddingFit": fit,
                    "bestBulletSimilarity": 0.5,
                    "titleRoleMatch": 1.0,
                    "levelMatch": 1.0,
                    "locationMatch": 1.0,
                    "watchlisted": 0.0,
                    "sourcePrior": 0.8,
                    "ageHours": 12.0,
                    "descriptionLength": 3200.0,
                    "llmFit": None,
                },
            }
            for fit in fits
        ],
    }


def wait_for_run(client: TestClient, run_id: str, token: str) -> dict[str, Any]:
    deadline = time.monotonic() + 120
    while time.monotonic() < deadline:
        run: dict[str, Any] = client.get(f"/runs/{run_id}", headers=auth(token)).json()
        if run["status"] not in ("queued", "running"):
            return run
        time.sleep(0.05)
    raise AssertionError("training run did not finish")


# --- Auth -------------------------------------------------------------------------------------


def test_probes_and_metrics_need_no_token(client: TestClient) -> None:
    assert client.get("/healthz").json() == {"status": "UP"}
    assert client.get("/readyz").json() == {"status": "UP"}
    metrics = client.get("/metrics")
    assert metrics.status_code == 200
    assert "ranker_score_requests_total" in metrics.text


def test_missing_token_is_401(client: TestClient) -> None:
    response = client.post("/score", json=score_body())
    assert response.status_code == 401
    assert response.headers["WWW-Authenticate"].startswith("Bearer")


def test_token_without_internal_scope_is_403(client: TestClient, make_token: TokenFactory) -> None:
    assert (
        client.post("/score", json=score_body(), headers=auth(make_token(scope="openid profile"))).status_code
        == 403
    )


@pytest.mark.parametrize(
    "kwargs",
    [
        {"expires_in": -120},  # expired beyond the 30 s leeway
        {"issuer": "https://evil.example"},
        {"kid": "rotated-away"},
    ],
)
def test_invalid_tokens_are_401(client: TestClient, make_token: TokenFactory, kwargs: dict[str, Any]) -> None:
    assert client.get("/runs", headers=auth(make_token(**kwargs))).status_code == 401


def test_token_signed_by_another_key_is_401(client: TestClient, make_token: TokenFactory) -> None:
    other = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    assert client.get("/runs", headers=auth(make_token(key=other))).status_code == 401


def test_garbage_token_is_401(client: TestClient) -> None:
    assert client.get("/runs", headers=auth("not.a.jwt")).status_code == 401


def test_auth_can_be_disabled_for_local_development(settings: Settings) -> None:
    local = settings.model_copy(update={"auth_disabled": True})
    with TestClient(create_app(local, feature_source=FakeFeatureSource())) as c:
        assert c.post("/score", json=score_body()).status_code == 200


# --- Scoring and training ---------------------------------------------------------------------


def test_score_uses_the_heuristic_before_any_training(client: TestClient, make_token: TokenFactory) -> None:
    body = score_body(uuid.uuid4())
    response = client.post("/score", json=body, headers=auth(make_token()))

    assert response.status_code == 200
    payload = response.json()
    assert payload["model"] == "heuristic-v1"
    assert [s["postingId"] for s in payload["scores"]] == [i["postingId"] for i in body["items"]]
    high, low = (s["score"] for s in payload["scores"])
    assert 0.0 <= low < high <= 1.0


def test_score_validates_the_request(client: TestClient, make_token: TokenFactory) -> None:
    bad = {"items": [{"postingId": "not-a-uuid", "features": {}}]}
    assert client.post("/score", json=bad, headers=auth(make_token())).status_code == 422


def test_train_then_score_with_the_trained_model(client: TestClient, make_token: TokenFactory) -> None:
    token = make_token()
    container = client.app.state.container  # type: ignore[attr-defined]
    for sample in synthetic_samples(users=3, days=10):
        container.feedback.add(sample)

    accepted = client.post("/train", json={"userId": None}, headers=auth(token))
    assert accepted.status_code == 202
    assert accepted.json()["scope"] == "global"
    run = wait_for_run(client, accepted.json()["runId"], token)

    assert run["status"] == "succeeded"
    assert run["modelVersion"] == "global-v1"
    assert run["metrics"]["pairwiseAccuracy"] > 0.7
    assert {"ndcgAt10", "bestEpoch", "trainPairs"} <= run["metrics"].keys()

    payload = client.post("/score", json=score_body(uuid.uuid4()), headers=auth(token)).json()
    assert payload["model"] == "global-v1"
    high, low = (s["score"] for s in payload["scores"])
    assert 0.0 <= low < high <= 1.0

    listed = client.get("/runs", params={"scope": "global"}, headers=auth(token)).json()["items"]
    assert [r["id"] for r in listed] == [run["id"]]


def test_train_without_a_body_trains_the_global_model(client: TestClient, make_token: TokenFactory) -> None:
    response = client.post("/train", headers=auth(make_token()))
    assert response.status_code == 202
    run = wait_for_run(client, response.json()["runId"], make_token())
    assert run["status"] == "skipped"  # empty database


def test_user_training_request_with_too_little_feedback_is_skipped(
    client: TestClient, make_token: TokenFactory
) -> None:
    user = uuid.uuid4()
    response = client.post("/train", json={"userId": str(user)}, headers=auth(make_token()))
    run = wait_for_run(client, response.json()["runId"], make_token())
    assert run["scope"] == "user"
    assert run["userId"] == str(user)
    assert run["status"] == "skipped"


def test_unknown_run_is_404(client: TestClient, make_token: TokenFactory) -> None:
    assert client.get(f"/runs/{uuid.uuid4()}", headers=auth(make_token())).status_code == 404


def test_issuer_check_uses_configuration(client: TestClient, make_token: TokenFactory) -> None:
    assert client.get("/runs", headers=auth(make_token(issuer=ISSUER))).status_code == 200
