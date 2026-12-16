"""Finds and caches the model that should score a given user's postings.

Resolution order: the user's own fine-tuned model -> the global model -> none (the caller then
falls back to the heuristic). The pointer "which version is current" comes from ``training_run``
and is cached for a short TTL so /score does not hit the database on every call; the loaded
networks themselves are cached by version, which is immutable.
"""

from __future__ import annotations

import logging
import threading
import time
from collections.abc import Callable
from uuid import UUID

from jobradar_ranker.application.ports import ArtifactStore, RunScope, TrainingRunRepository
from jobradar_ranker.ml.model import ModelArtifact, deserialise

log = logging.getLogger(__name__)


class ModelRegistry:
    def __init__(
        self,
        runs: TrainingRunRepository,
        store: ArtifactStore,
        pointer_ttl_seconds: float = 30.0,
        clock: Callable[[], float] = time.monotonic,
    ) -> None:
        self._runs = runs
        self._store = store
        self._ttl = pointer_ttl_seconds
        self._clock = clock
        self._lock = threading.Lock()
        self._models: dict[str, ModelArtifact] = {}
        self._pointers: dict[UUID | None, tuple[str | None, float]] = {}

    def resolve(self, user_id: UUID | None) -> ModelArtifact | None:
        if user_id is not None:
            personal = self._load(self._current_version(user_id))
            if personal is not None:
                return personal
        return self._load(self._current_version(None))

    def global_model(self) -> ModelArtifact | None:
        return self._load(self._current_version(None))

    def invalidate(self) -> None:
        """Called after a training run finishes so the new version is picked up immediately."""
        with self._lock:
            self._pointers.clear()

    def _current_version(self, user_id: UUID | None) -> str | None:
        now = self._clock()
        with self._lock:
            cached = self._pointers.get(user_id)
            if cached is not None and now - cached[1] < self._ttl:
                return cached[0]
        scope = RunScope.USER if user_id is not None else RunScope.GLOBAL
        run = self._runs.latest_succeeded(scope, user_id)
        version = run.model_version if run else None
        with self._lock:
            self._pointers[user_id] = (version, now)
        return version

    def _load(self, version: str | None) -> ModelArtifact | None:
        if version is None:
            return None
        with self._lock:
            if version in self._models:
                return self._models[version]
        data = self._store.load(version)
        if data is None:
            log.error("model %s is recorded as trained but its artifact is missing", version)
            return None
        try:
            artifact = deserialise(data)
        except (ValueError, RuntimeError, KeyError):
            log.exception("model %s could not be loaded", version)
            return None
        with self._lock:
            self._models[version] = artifact
        return artifact
