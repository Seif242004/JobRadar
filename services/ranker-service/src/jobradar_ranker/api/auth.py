"""JWT verification against identity-service's JWKS.

The ranker is internal-only: every caller (matching-service, the scheduler of another service, an
operator) presents a client-credentials token, and the token must carry scope ``internal``, the same
rule the Java starter applies to ``/internal/**``. Signature (RS256 only, so an attacker cannot
downgrade to ``none`` or HS256), expiry and issuer are checked.
"""

from __future__ import annotations

import threading
import time
from collections.abc import Callable
from dataclasses import dataclass
from typing import Annotated, Any

import httpx
import jwt
from fastapi import Depends, HTTPException, Request, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer

JwksLoader = Callable[[], dict[str, Any]]

# Refetch the JWKS at most this often when a token names an unknown key id (key rotation).
JWKS_REFRESH_COOLDOWN_SECONDS = 60.0


def http_jwks_loader(uri: str, timeout: float = 5.0) -> JwksLoader:
    def load() -> dict[str, Any]:
        response = httpx.get(uri, timeout=timeout)
        response.raise_for_status()
        body: dict[str, Any] = response.json()
        return body

    return load


@dataclass(frozen=True, slots=True)
class Principal:
    subject: str
    scopes: frozenset[str]


class InvalidTokenError(Exception):
    pass


class JwtVerifier:
    def __init__(
        self,
        jwks_loader: JwksLoader,
        issuer: str | None,
        required_scope: str,
        clock: Callable[[], float] = time.monotonic,
    ) -> None:
        self._load = jwks_loader
        self._issuer = issuer
        self._required_scope = required_scope
        self._clock = clock
        self._lock = threading.Lock()
        self._keys: dict[str, Any] = {}
        self._fetched_at = -JWKS_REFRESH_COOLDOWN_SECONDS

    def verify(self, token: str) -> Principal:
        try:
            header = jwt.get_unverified_header(token)
        except jwt.PyJWTError as e:
            raise InvalidTokenError("malformed token") from e
        key = self._key_for(header.get("kid"))
        try:
            claims = jwt.decode(
                token,
                key=key,
                algorithms=["RS256"],
                issuer=self._issuer,
                options={"require": ["exp", "sub"], "verify_aud": False},
                leeway=30,
            )
        except jwt.PyJWTError as e:
            raise InvalidTokenError(str(e)) from e
        scopes = frozenset(str(claims.get("scope", "")).split())
        if self._required_scope not in scopes:
            raise PermissionError(f"scope '{self._required_scope}' required")
        return Principal(subject=str(claims["sub"]), scopes=scopes)

    def _key_for(self, kid: str | None) -> Any:
        with self._lock:
            known = kid in self._keys if kid else len(self._keys) == 1
            if not known and self._clock() - self._fetched_at >= JWKS_REFRESH_COOLDOWN_SECONDS:
                self._refresh()
            if kid is None:
                if len(self._keys) == 1:
                    return next(iter(self._keys.values()))
                raise InvalidTokenError("token names no key id")
            if kid not in self._keys:
                raise InvalidTokenError("unknown signing key")
            return self._keys[kid]

    def _refresh(self) -> None:
        self._fetched_at = self._clock()
        try:
            jwks = jwt.PyJWKSet.from_dict(self._load())
        except (httpx.HTTPError, jwt.PyJWTError, ValueError) as e:
            raise InvalidTokenError("signing keys unavailable") from e
        self._keys = {k.key_id or f"key-{i}": k.key for i, k in enumerate(jwks.keys)}


_bearer = HTTPBearer(auto_error=False)


def require_internal(
    request: Request,
    credentials: Annotated[HTTPAuthorizationCredentials | None, Depends(_bearer)],
) -> Principal:
    """FastAPI dependency guarding every business endpoint."""
    verifier: JwtVerifier | None = request.app.state.container.verifier
    if verifier is None:  # RANKER_AUTH_DISABLED=true (local development only)
        return Principal(subject="anonymous", scopes=frozenset({"internal"}))
    if credentials is None:
        raise HTTPException(
            status.HTTP_401_UNAUTHORIZED, "bearer token required", {"WWW-Authenticate": "Bearer"}
        )
    try:
        return verifier.verify(credentials.credentials)
    except InvalidTokenError as e:
        raise HTTPException(
            status.HTTP_401_UNAUTHORIZED,
            "invalid token",
            {"WWW-Authenticate": 'Bearer error="invalid_token"'},
        ) from e
    except PermissionError as e:
        raise HTTPException(status.HTTP_403_FORBIDDEN, str(e)) from e
