"""Prometheus metrics (scraped at GET /metrics). Labels are kept low-cardinality: never a user id."""

from __future__ import annotations

from prometheus_client import Counter, Gauge, Histogram

SCORE_REQUESTS = Counter(
    "ranker_score_requests_total", "POST /score calls by the kind of model that answered", ["model_kind"]
)
SCORED_ITEMS = Counter("ranker_scored_items_total", "Postings scored", ["model_kind"])
SCORE_LATENCY = Histogram(
    "ranker_score_latency_seconds",
    "Time to score one /score request",
    buckets=(0.001, 0.0025, 0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1.0),
)
FEEDBACK_EVENTS = Counter("ranker_feedback_events_total", "feedback.recorded events by outcome", ["outcome"])
TRAINING_RUNS = Counter("ranker_training_runs_total", "Finished training runs", ["scope", "status"])
TRAINING_DURATION = Histogram(
    "ranker_training_duration_seconds",
    "Wall time of a training run",
    ["scope"],
    buckets=(1, 5, 15, 30, 60, 300, 900),
)
GLOBAL_MODEL_ACCURACY = Gauge(
    "ranker_global_model_pairwise_accuracy", "Held-out pairwise accuracy of the latest global model"
)
GLOBAL_MODEL_NDCG = Gauge("ranker_global_model_ndcg_at_10", "Held-out NDCG@10 of the latest global model")
