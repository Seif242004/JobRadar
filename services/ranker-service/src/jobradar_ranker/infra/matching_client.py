"""Fetches the stored feature vector from matching-service.

Thin events, fat queries (docs/v2/05-events.md): ``feedback.recorded`` carries only ids, so the
vector that was shown to the user comes from ``GET /internal/matches/{userId}/{postingId}``.
"""

from __future__ import annotations

from typing import Any
from uuid import UUID

import httpx

from jobradar_ranker.application.ports import TransientError
from jobradar_ranker.domain.features import FeatureVector
from jobradar_ranker.infra.service_token import ServiceTokenProvider


class MatchingClient:
    def __init__(self, http: httpx.Client, tokens: ServiceTokenProvider) -> None:
        self._http = http
        self._tokens = tokens

    def features_for(self, user_id: UUID, posting_id: UUID) -> FeatureVector | None:
        path = f"/internal/matches/{user_id}/{posting_id}"
        response = self._get(path)
        if response.status_code == 401:
            # Cached token rejected (revoked, or identity rotated its key): fetch a fresh one once.
            self._tokens.invalidate()
            response = self._get(path)
        if response.status_code == 404:
            return None
        if response.status_code >= 500 or response.status_code in (401, 403, 429):
            raise TransientError(f"matching-service returned {response.status_code} for {path}")
        if response.status_code != 200:
            return None  # other 4xx: the request itself is wrong and will not get better
        features = _extract_features(response.json())
        return FeatureVector.from_wire(features) if features is not None else None

    def _get(self, path: str) -> httpx.Response:
        try:
            return self._http.get(path, headers={"Authorization": f"Bearer {self._tokens.token()}"})
        except httpx.HTTPError as e:
            raise TransientError(f"matching-service unreachable: {e}") from e


def _extract_features(body: Any) -> dict[str, Any] | None:
    """The vector lives under ``features``; ``explanation.features`` is accepted as well."""
    if not isinstance(body, dict):
        return None
    explanation = body.get("explanation")
    nested = explanation.get("features") if isinstance(explanation, dict) else None
    for candidate in (body.get("features"), nested):
        if isinstance(candidate, dict):
            return candidate
    return None
