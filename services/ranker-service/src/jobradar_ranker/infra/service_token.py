"""Client-credentials token for calling other services' /internal endpoints.

The Python twin of the starter's ServiceTokenProvider: POST the token URI with
``grant_type=client_credentials&scope=internal`` and HTTP Basic client authentication, cache the
token, refresh it a minute before it expires. Thread-safe, because the Kafka consumer thread and
request handlers can ask at the same time.
"""

from __future__ import annotations

import threading
import time
from collections.abc import Callable

import httpx

from jobradar_ranker.application.ports import TransientError

REFRESH_MARGIN_SECONDS = 60.0
DEFAULT_EXPIRES_IN = 300.0


class ServiceTokenProvider:
    def __init__(
        self,
        token_uri: str,
        client_id: str,
        client_secret: str | None,
        http: httpx.Client,
        clock: Callable[[], float] = time.monotonic,
    ) -> None:
        self._token_uri = token_uri
        self._client_id = client_id
        self._client_secret = client_secret
        self._http = http
        self._clock = clock
        self._lock = threading.Lock()
        self._token: str | None = None
        self._expires_at = 0.0

    def token(self) -> str:
        with self._lock:
            if self._token is None or self._clock() >= self._expires_at - REFRESH_MARGIN_SECONDS:
                self._refresh()
            assert self._token is not None
            return self._token

    def invalidate(self) -> None:
        """Forget the cached token (after a 401: it may have been revoked or the key rotated)."""
        with self._lock:
            self._token = None

    def _refresh(self) -> None:
        if not self._client_secret:
            raise TransientError("SERVICE_CLIENT_SECRET is not set; cannot obtain a service token")
        try:
            response = self._http.post(
                self._token_uri,
                data={"grant_type": "client_credentials", "scope": "internal"},
                auth=(self._client_id, self._client_secret),
            )
        except httpx.HTTPError as e:
            raise TransientError(f"token endpoint unreachable: {e}") from e
        if response.status_code != 200:
            raise TransientError(f"token endpoint returned {response.status_code}")
        body = response.json()
        token = body.get("access_token")
        if not token:
            raise TransientError("identity-service returned no access_token")
        expires_in = body.get("expires_in")
        self._token = str(token)
        self._expires_at = self._clock() + (
            float(expires_in) if isinstance(expires_in, int | float) else DEFAULT_EXPIRES_IN
        )
