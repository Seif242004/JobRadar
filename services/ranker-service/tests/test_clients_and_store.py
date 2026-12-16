"""HTTP clients (token + matching) against httpx.MockTransport, and the artifact store."""

from __future__ import annotations

import base64
import io
import uuid
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs

import httpx
import pytest

from jobradar_ranker.application.ports import TransientError
from jobradar_ranker.infra.matching_client import MatchingClient
from jobradar_ranker.infra.model_store import ModelStore
from jobradar_ranker.infra.service_token import ServiceTokenProvider

TOKEN_URI = "http://identity:8081/oauth2/token"


class Clock:
    def __init__(self) -> None:
        self.now = 1000.0

    def __call__(self) -> float:
        return self.now


class TokenServer:
    def __init__(self, expires_in: int = 300) -> None:
        self.requests: list[httpx.Request] = []
        self.expires_in = expires_in

    def __call__(self, request: httpx.Request) -> httpx.Response:
        self.requests.append(request)
        return httpx.Response(
            200,
            json={
                "access_token": f"t{len(self.requests)}",
                "expires_in": self.expires_in,
                "token_type": "Bearer",
            },
        )


def provider(server: TokenServer, clock: Clock, secret: str | None = "s3cret") -> ServiceTokenProvider:
    return ServiceTokenProvider(
        TOKEN_URI, "ranker-service", secret, httpx.Client(transport=httpx.MockTransport(server)), clock
    )


def test_token_request_uses_client_credentials_with_basic_auth() -> None:
    server, clock = TokenServer(), Clock()
    assert provider(server, clock).token() == "t1"

    (request,) = server.requests
    assert request.method == "POST"
    assert str(request.url) == TOKEN_URI
    assert parse_qs(request.content.decode()) == {"grant_type": ["client_credentials"], "scope": ["internal"]}
    expected = base64.b64encode(b"ranker-service:s3cret").decode()
    assert request.headers["Authorization"] == f"Basic {expected}"


def test_token_is_cached_until_a_minute_before_expiry() -> None:
    server, clock = TokenServer(expires_in=300), Clock()
    tokens = provider(server, clock)
    assert tokens.token() == "t1"
    clock.now += 230
    assert tokens.token() == "t1"
    clock.now += 20  # 250 s in: inside the 60 s refresh margin
    assert tokens.token() == "t2"


def test_missing_client_secret_is_a_transient_configuration_error() -> None:
    with pytest.raises(TransientError, match="SERVICE_CLIENT_SECRET"):
        provider(TokenServer(), Clock(), secret=None).token()


def matching(handler: Any, server: TokenServer | None = None) -> MatchingClient:
    tokens = provider(server or TokenServer(), Clock())
    http = httpx.Client(base_url="http://matching:8084", transport=httpx.MockTransport(handler))
    return MatchingClient(http, tokens)


def test_fetches_the_stored_feature_vector_with_a_bearer_token() -> None:
    user, posting = uuid.uuid4(), uuid.uuid4()
    seen: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        return httpx.Response(
            200, json={"postingId": str(posting), "features": {"embeddingFit": 0.66, "llmFit": None}}
        )

    vector = matching(handler).features_for(user, posting)

    assert vector is not None
    assert vector.embedding_fit == 0.66
    assert seen[0].url.path == f"/internal/matches/{user}/{posting}"
    assert seen[0].headers["Authorization"] == "Bearer t1"


def test_features_nested_in_the_explanation_are_accepted() -> None:
    client = matching(lambda _: httpx.Response(200, json={"explanation": {"features": {"levelMatch": 1}}}))
    vector = client.features_for(uuid.uuid4(), uuid.uuid4())
    assert vector is not None
    assert vector.level_match == 1.0


def test_unknown_match_returns_none() -> None:
    assert matching(lambda _: httpx.Response(404)).features_for(uuid.uuid4(), uuid.uuid4()) is None


@pytest.mark.parametrize("status", [500, 503, 429])
def test_server_errors_are_transient(status: int) -> None:
    with pytest.raises(TransientError):
        matching(lambda _: httpx.Response(status)).features_for(uuid.uuid4(), uuid.uuid4())


def test_a_401_refreshes_the_token_and_retries_once() -> None:
    server = TokenServer()
    responses = iter([httpx.Response(401), httpx.Response(200, json={"features": {"embeddingFit": 0.5}})])
    auth_headers: list[str] = []

    def handler(request: httpx.Request) -> httpx.Response:
        auth_headers.append(request.headers["Authorization"])
        return next(responses)

    vector = matching(handler, server).features_for(uuid.uuid4(), uuid.uuid4())
    assert vector is not None
    assert auth_headers == ["Bearer t1", "Bearer t2"]


def test_connection_errors_are_transient() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ConnectError("refused", request=request)

    with pytest.raises(TransientError):
        matching(handler).features_for(uuid.uuid4(), uuid.uuid4())


# --- Model store ------------------------------------------------------------------------------


class FakeS3:
    def __init__(self) -> None:
        self.objects: dict[tuple[str, str], bytes] = {}

    def put_object(self, Bucket: str, Key: str, Body: bytes) -> None:  # noqa: N803 - boto3 names
        self.objects[(Bucket, Key)] = Body

    def get_object(self, Bucket: str, Key: str) -> dict[str, Any]:  # noqa: N803
        if (Bucket, Key) not in self.objects:
            raise KeyError(Key)
        return {"Body": io.BytesIO(self.objects[(Bucket, Key)])}


def test_local_store_round_trip(tmp_path: Path) -> None:
    store = ModelStore(tmp_path)
    assert store.save("global-v1", b"weights") == str(tmp_path / "global-v1.pt")
    assert store.load("global-v1") == b"weights"
    assert store.load("global-v2") is None


def test_store_mirrors_to_s3_and_restores_a_missing_local_copy(tmp_path: Path) -> None:
    s3 = FakeS3()
    ModelStore(tmp_path / "a", s3=s3, bucket="models", prefix="ranker/").save("global-v3", b"w3")  # type: ignore[arg-type]
    assert s3.objects[("models", "ranker/global-v3.pt")] == b"w3"

    fresh = ModelStore(tmp_path / "b", s3=s3, bucket="models", prefix="ranker/")  # type: ignore[arg-type]
    assert fresh.load("global-v3") == b"w3"
    assert (tmp_path / "b" / "global-v3.pt").read_bytes() == b"w3"
    assert fresh.load("global-v4") is None


def test_store_rejects_path_traversal(tmp_path: Path) -> None:
    with pytest.raises(ValueError, match="unsafe"):
        ModelStore(tmp_path).save("../../etc/passwd", b"x")
