# ranker-service

The learned ranker of JobRadar v2 (Python 3.12+, FastAPI, PyTorch, Pydantic v2, port 8090).
matching-service sends it the feature vectors of a user's candidate postings and gets back one
score per posting; the final fit blends embedding, ranker and LLM scores (docs/v2/08-ai-agent.md §3).

```
feedback.recorded ──Kafka──▶ consumer ──GET /internal/matches/{u}/{p}──▶ matching-service
                                │                (client-credentials token from identity)
                                ▼
                      feedback_sample (Postgres)
                                │  nightly cron / POST /train
                                ▼
                 RankNet training ──▶ model artifact (MODEL_DIR, S3/MinIO) + training_run row
                                                                   │
matching-service ──POST /score──▶ user model → global model → heuristic
```

## The model, in interview terms

**Problem.** For each user we want to order postings so the ones they would apply to come first.
We never observe "the right score" for a posting, only choices: on a given day the user applied to
some postings and skipped others. That is a *learning-to-rank* problem with implicit feedback.

**Features (10 raw, 11 model inputs).** Per (user, posting): embedding fit (cosine between CV and
posting embeddings), best-bullet similarity, title/role match, level match, location/remote match,
company on watchlist, source quality prior, posting age, description length, and the LLM fit when
the LLM reranked the posting. They are normalised by a **fixed, versioned formula**
(`domain/features.py`), not by statistics learned from data, so training and serving can never
disagree and an artifact is valid as long as its `featureSpecVersion` matches:

| Feature | Normalisation |
| --- | --- |
| embeddingFit, bestBulletSimilarity | clamp to [-1, 1] (they are cosines) |
| titleRoleMatch, levelMatch, locationMatch, watchlisted, sourcePrior | clamp to [0, 1] |
| ageHours | `log1p(h) / log1p(720)`, capped at 2: 30 days = 1.0; hour 1 vs 24 matters, 500 vs 524 does not |
| descriptionLength | `log1p(chars) / log1p(10000)`, capped at 1.5 |
| llmFit | value, or 0 when absent, **plus** an `llmFitPresent` 0/1 input, so "no LLM opinion" is not read as "terrible fit" |

**Network.** A two-layer MLP: 11 → 32 ReLU (dropout 0.1) → 1 logit; `score = sigmoid(logit)`.
Small on purpose: ten features and a few thousand pairs a month cannot support a deep model, and
this one trains in seconds on a CPU, which makes per-user fine-tuning cheap.

**Loss: RankNet (pairwise logistic).** For a pair where the user preferred posting *i* over *j*,
the model's probability that *i* ranks above *j* is `σ(s_i − s_j)`; the loss is the cross-entropy
against "i wins", which simplifies to `softplus(−(s_i − s_j)) = log(1 + e^(s_j − s_i))`. It only
cares about *differences*, so it optimises the ordering directly. Consequently the absolute score
is a monotone ranking score, not a calibrated probability of applying.

**Pairs.** APPLIED or SAVED beats SKIPPED or HIDDEN, only **within the same user and the same day
window** (`domain/feedback.py`). Comparing inside one user and one day cancels out everything that
is constant there (the user's taste, the size of that day's feed), which absolute click labels
cannot. If the user changed their mind on a posting the same day, the latest feedback wins. Pairs
per group are capped (200, seeded sampling) so one hyperactive day cannot dominate the loss.

**Training discipline (`ml/training.py`).**
- *Deterministic*: one seed drives the group split, pair sampling, weight init, shuffling and
  dropout (`torch.random.fork_rng`, so the seeding never leaks into other threads). Same data +
  same seed = bit-identical weights (there is a test for it).
- *Held-out split by group*: whole (user, day) groups go to validation (20 %), never single pairs,
  so the same posting is never on both sides.
- *Early stopping* on validation RankNet loss (patience 15, best weights restored).
- *Metrics* on the validation set, recorded in `training_run.metrics`: pairwise accuracy and
  NDCG@10 (graded relevance APPLIED = 2, SAVED = 1, else 0), **next to the same metrics for the
  heuristic baseline**, so each run shows whether learning actually beat the hand-tuned formula.
  On the synthetic test data (3 200 events, 20 users) a run gets ≈0.97 pairwise accuracy and
  ≈0.95 NDCG@10 against ≈0.84 / ≈0.83 for the heuristic.

**Global, then personal.** A global model is trained on everyone's feedback. Once a user has
**≥ 30 feedback events**, a personal model is *fine-tuned from the global weights* (5× smaller
learning rate, 10× weight decay, fewer epochs): it starts from what works for everyone and moves
only as far as that user's data justifies. Below the threshold their postings are scored by the
global model.

**Cold start: transparent heuristic.** Until any model exists, `/score` answers with a weighted
sum of the normalised features (`domain/heuristic.py`; weights add up to 1: embedding fit 0.30,
best bullet 0.15, title 0.15, level 0.08, location 0.08, LLM fit 0.10, source prior 0.05,
freshness 0.05, watchlist 0.04; a missing LLM fit has its weight spread over the rest). The
response names the model that answered (`heuristic-v1`, `global-v3`, `user-<id>-v2`), so a match
explanation can always say why a score is what it is.

## API

All endpoints except `/healthz`, `/readyz` and `/metrics` need a JWT signed by identity-service
(RS256, verified against `JWKS_URI`, issuer `JWT_ISSUER`) with scope `internal`.
`RANKER_AUTH_DISABLED=true` turns this off for local development only.

| Method | Path | Notes |
| --- | --- | --- |
| POST | `/score` | `{"userId", "items": [{"postingId", "features": {…10 features…}}]}` → `{"model", "scores": [{"postingId", "score"}]}`, score in [0, 1] |
| POST | `/train` | `{"userId": null \| uuid}` → `202 {"runId", "scope", "status": "queued"}`; runs on a background worker |
| GET | `/runs` | `?limit=&scope=global\|user&userId=` → `{"items": [run…]}` |
| GET | `/runs/{id}` | one run: status `queued \| running \| succeeded \| skipped \| failed`, samples, pairs, metrics, modelVersion |
| GET | `/healthz` | liveness (no dependencies checked) |
| GET | `/readyz` | readiness (database reachable) |
| GET | `/metrics` | Prometheus: score requests/latency by model kind, feedback outcomes, training runs, global model accuracy and NDCG |

## Feedback ingestion

Topic `jobradar.feedback.v1`, group `ranker-service`, JSON `EventEnvelope<FeedbackRecorded>`
validated with Pydantic (unknown fields ignored). For each `feedback.recorded` the consumer fetches
the stored feature vector from `GET /internal/matches/{userId}/{postingId}` on matching-service
(field `features`), using a client-credentials token from identity (`POST SERVICE_TOKEN_URI`,
Basic client auth, `scope=internal`, cached until a minute before expiry), and stores a
`feedback_sample` stamped with the event's `occurredAt`.

- **Idempotent** by `eventId`: it is the table's primary key; a redelivery is detected before the
  HTTP call and a race is caught by the key.
- **At-least-once**: the offset is committed after the record is handled.
- **Retries**: transient failures (timeouts, 5xx, 429) are retried three times with exponential
  backoff (1 s, 2 s, 4 s), then the record goes to `jobradar.feedback.v1.dlt`; malformed messages go
  there at once. A match that does not exist (404) is skipped.

## Storage

Own database (`DATABASE_URL`, SQLAlchemy 2 + psycopg 3). Tables are created on startup
(`create_all`, idempotent); with two tables Alembic would be ceremony until the first column change.

- `training_run(id, scope, user_id, started_at, finished_at, samples, pairs, metrics jsonb, model_version, status)`
- `feedback_sample(event_id pk, user_id, posting_id, kind, features jsonb, created_at)`

Artifacts are written with `torch.save` to `MODEL_DIR/<modelVersion>.pt` (atomic rename) and, when
`S3_ENDPOINT`/`S3_BUCKET` are set, mirrored to S3/MinIO (credentials from the standard `AWS_*`
variables). A container that lacks a local copy downloads it on first use. Artifacts hold only
tensors and primitives and are loaded with `weights_only=True`, so a tampered file cannot execute
code.

## Configuration

| Variable | Default |
| --- | --- |
| `PORT` | 8090 |
| `DATABASE_URL` | `postgresql+psycopg://ranker@localhost:5432/ranker` (put the password in the env, never in a file) |
| `MODEL_DIR` | `./models` (`/var/lib/ranker/models` in the image) |
| `S3_ENDPOINT`, `S3_BUCKET`, `S3_PREFIX` | unset, unset, `ranker/` |
| `JWKS_URI`, `JWT_ISSUER` | `http://localhost:8081/.well-known/jwks.json`, `https://jobradar.dev` |
| `RANKER_AUTH_DISABLED` | `false` |
| `SERVICE_TOKEN_URI`, `SERVICE_CLIENT_ID`, `SERVICE_CLIENT_SECRET` | `http://localhost:8081/oauth2/token`, `ranker-service`, none |
| `MATCHING_BASE_URL` | `http://localhost:8084` |
| `KAFKA_BOOTSTRAP_SERVERS`, `FEEDBACK_TOPIC`, `KAFKA_CONSUMER_GROUP` | `localhost:9092`, `jobradar.feedback.v1`, `ranker-service` |
| `RANKER_CONSUMER_ENABLED` | `true` |
| `RANKER_RETRAIN_ENABLED`, `RANKER_RETRAIN_CRON` | `true`, `0 2 * * *` (UTC) |
| `RANKER_MIN_USER_EVENTS`, `RANKER_MIN_GLOBAL_PAIRS`, `RANKER_SEED` | 30, 20, 42 |

## Code layout

```
src/jobradar_ranker/
  domain/        features + normalisation, feedback & pair building, heuristic, ranking metrics (pure Python)
  ml/            the MLP, artifact (de)serialisation, RankNet training loop
  application/   use cases: scoring, training runs, feedback ingestion, model registry; ports (Protocols)
  infra/         SQLAlchemy repositories, Kafka consumer, matching & token clients, model store, scheduler
  api/           FastAPI routes, request/response schemas, JWT verification
  wiring.py      composition root; main.py app factory + entry point
```

## Development

```bash
python3.12 -m venv .venv
.venv/bin/pip install torch --index-url https://download.pytorch.org/whl/cpu   # or: pip install torch
.venv/bin/pip install -e ".[dev]"
.venv/bin/ruff check . && .venv/bin/ruff format --check .
.venv/bin/mypy
.venv/bin/pytest
RANKER_AUTH_DISABLED=true RANKER_CONSUMER_ENABLED=false DATABASE_URL=sqlite:///ranker.db .venv/bin/jobradar-ranker
docker build -t jobradar/ranker-service services/ranker-service
```

Tests use SQLite, an in-memory JWKS from a freshly generated RSA key, httpx `MockTransport` for
identity and matching, and the Kafka-agnostic `RecordProcessor`, so they never touch the network.
Tests that need PyTorch skip with a reason when it is not installed.
