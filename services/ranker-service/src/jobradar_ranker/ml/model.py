"""The ranking network and its (de)serialisation."""

from __future__ import annotations

import io
from collections.abc import Sequence
from dataclasses import dataclass
from datetime import datetime
from typing import Any

import torch
from torch import nn

from jobradar_ranker.domain.features import FEATURE_SPEC_VERSION, INPUT_DIM, FeatureVector, normalise

ARTIFACT_FORMAT = 1


class RankerMLP(nn.Module):
    """Two-layer MLP: 11 normalised inputs -> ``hidden`` ReLU units -> one logit.

    Small on purpose: ten features and a few thousand pairs per month cannot support a deep model,
    and a small one trains in seconds on CPU, so a per-user fine-tune is cheap.
    """

    def __init__(self, input_dim: int = INPUT_DIM, hidden: int = 32, dropout: float = 0.1) -> None:
        super().__init__()
        self.input_dim = input_dim
        self.hidden = hidden
        self.net = nn.Sequential(
            nn.Linear(input_dim, hidden),
            nn.ReLU(),
            nn.Dropout(dropout),
            nn.Linear(hidden, 1),
        )

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        """Returns one unbounded logit per row; ``sigmoid(logit)`` is the score in [0, 1]."""
        out: torch.Tensor = self.net(x).squeeze(-1)
        return out


def to_tensor(features: Sequence[FeatureVector]) -> torch.Tensor:
    return torch.tensor([normalise(f) for f in features], dtype=torch.float32).reshape(-1, INPUT_DIM)


def score(model: RankerMLP, features: Sequence[FeatureVector]) -> list[float]:
    """Scores feature vectors with ``sigmoid(logit)``.

    RankNet only constrains score *differences*, so the absolute value is a monotone ranking
    score rather than a calibrated probability of applying; that is all the blend in matching needs.
    """
    if not features:
        return []
    model.eval()
    with torch.no_grad():
        probs = torch.sigmoid(model(to_tensor(features)))
    return [float(p) for p in probs]


@dataclass(frozen=True, slots=True)
class ModelArtifact:
    model: RankerMLP
    model_version: str
    trained_at: datetime


def serialise(model: RankerMLP, model_version: str, trained_at: datetime) -> bytes:
    """Saves the weights plus everything needed to rebuild the module (no pickled classes)."""
    payload: dict[str, Any] = {
        "format": ARTIFACT_FORMAT,
        "featureSpecVersion": FEATURE_SPEC_VERSION,
        "inputDim": model.input_dim,
        "hidden": model.hidden,
        "modelVersion": model_version,
        "trainedAt": trained_at.isoformat(),
        "stateDict": model.state_dict(),
    }
    buffer = io.BytesIO()
    torch.save(payload, buffer)
    return buffer.getvalue()


def deserialise(data: bytes) -> ModelArtifact:
    # weights_only=True refuses arbitrary pickled objects, so a tampered artifact cannot run code.
    payload = torch.load(io.BytesIO(data), map_location="cpu", weights_only=True)
    if payload.get("format") != ARTIFACT_FORMAT:
        raise ValueError(f"unsupported artifact format {payload.get('format')}")
    spec = payload.get("featureSpecVersion")
    if spec != FEATURE_SPEC_VERSION:
        raise ValueError(f"artifact uses feature spec {spec}, service uses {FEATURE_SPEC_VERSION}")
    model = RankerMLP(input_dim=int(payload["inputDim"]), hidden=int(payload["hidden"]))
    model.load_state_dict(payload["stateDict"])
    model.eval()
    return ModelArtifact(
        model=model,
        model_version=str(payload["modelVersion"]),
        trained_at=datetime.fromisoformat(str(payload["trainedAt"])),
    )
