"""Layering rules, the Python counterpart of the Java services' ArchUnit tests.

domain  <- ml <- application <- infra / api <- wiring / main
The domain is pure Python (no torch, no frameworks); use cases never import infrastructure.
"""

from __future__ import annotations

import ast
from pathlib import Path

import pytest

PACKAGE = Path(__file__).resolve().parents[1] / "src" / "jobradar_ranker"

FORBIDDEN: dict[str, tuple[str, ...]] = {
    "domain": (
        "jobradar_ranker.ml",
        "jobradar_ranker.application",
        "jobradar_ranker.infra",
        "jobradar_ranker.api",
        "jobradar_ranker.wiring",
        "torch",
        "fastapi",
        "sqlalchemy",
        "httpx",
    ),
    "ml": (
        "jobradar_ranker.application",
        "jobradar_ranker.infra",
        "jobradar_ranker.api",
        "fastapi",
        "sqlalchemy",
    ),
    "application": (
        "jobradar_ranker.infra",
        "jobradar_ranker.api",
        "jobradar_ranker.wiring",
        "fastapi",
        "sqlalchemy",
    ),
    "infra": ("jobradar_ranker.api", "jobradar_ranker.wiring", "fastapi"),
}


def imports_of(path: Path) -> set[str]:
    names: set[str] = set()
    for node in ast.walk(ast.parse(path.read_text())):
        if isinstance(node, ast.Import):
            names.update(alias.name for alias in node.names)
        elif isinstance(node, ast.ImportFrom) and node.module:
            names.add(node.module)
    return names


@pytest.mark.parametrize("layer", sorted(FORBIDDEN))
def test_layer_does_not_depend_on_outer_layers(layer: str) -> None:
    violations = [
        f"{path.relative_to(PACKAGE)} imports {name}"
        for path in (PACKAGE / layer).rglob("*.py")
        for name in imports_of(path)
        if any(name == banned or name.startswith(banned + ".") for banned in FORBIDDEN[layer])
    ]
    assert violations == []
