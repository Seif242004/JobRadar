# ADR 0011: A Python service for the learned ranker

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

Embedding similarity plus an LLM rerank (v1) ignores what each user actually applies to and skips.
A small learned model trained on that feedback can rank better and explain itself through features.
The owner's ML experience is in PyTorch.

## Decision

`ranker-service` in Python 3.12: FastAPI serves `POST /score`; a two-layer MLP over about ten
features is trained with a pairwise RankNet loss on same-day (applied, skipped) pairs; a global model
serves users with fewer than 30 feedback events; models are versioned artifacts in object storage and
promoted only when a held-out metric improves ([08](../08-ai-agent.md#3-learned-ranker),
[07](../07-flows.md#5-feedback-to-ranker-training)). It consumes `feedback.recorded` from Kafka,
accepts only `scope=internal` tokens and is called only by matching.

## Consequences

- The natural ecosystem for training, evaluation and iteration (PyTorch, NumPy, notebooks).
- A second language in CI and images (ruff, mypy, pytest; a CPU-only PyTorch image of several hundred MB).
- Matching must survive the ranker being down: the blend drops the ranker term and the explanation
  says so.
- Feature definitions live in two places (Java computes, Python consumes); the feature vector is
  stored on each match and validated by Pydantic, and a contract test pins the field names.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Train in Python, serve ONNX inside matching (JVM) | Removes a hop; a good later optimisation, but training still needs a Python job and model hand-off; kept as an option. |
| Tribuo / DJL in Java | Smaller ecosystem for ranking losses and experimentation. |
| Heuristic weights only | No personalisation; the user's feedback would be wasted. |
| Gradient-boosted trees (LightGBM LambdaRank) | Strong on tabular features and a valid alternative; the MLP was chosen for the owner's PyTorch experience and easy blending with embeddings later. |
