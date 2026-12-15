# 03. Services

Every service follows the same internal layout (enforced by an ArchUnit test in each service):

```
com.jobradar.<service>
├── api/          REST controllers and request/response DTOs (the only HTTP entry point)
├── domain/       entities, value objects, domain services; no Spring Web, no Kafka
├── application/  use cases: transactions, orchestration, event publication
├── infra/        repositories, Kafka listeners, HTTP clients to other services
└── config/       Spring configuration
```

Rules: `domain` depends on nothing else in the service; `api` and `infra` depend on `application`
and `domain`; nothing depends on `api`. Each service owns one PostgreSQL database and is the only
process that reads or writes it ([ADR 0004](adr/0004-database-per-service.md)).

Common to all Java services: Spring Boot 4.1, virtual threads on, `/actuator/health/{liveness,readiness}`,
`/actuator/prometheus`, OpenAPI at `/v3/api-docs`, RFC 9457 problem-detail errors, JWT resource
server (JWKS from identity-service), OpenTelemetry tracing, JSON logs.

---

## gateway

- **Responsibility:** single public entry point. Routes `/api/<service>/**` to the service, checks
  the JWT signature and expiry, applies a per-user token-bucket rate limit in Redis, sets CORS for the
  web app, adds `X-Request-Id`, strips any incoming `X-User-*` headers so a client cannot impersonate.
- **Data:** none (Redis buckets only).
- **Why separate:** one place for edge concerns; services never face the internet.

## identity-service

- **Responsibility:** invite-only sign-up, login, refresh-token rotation with reuse detection, logout,
  account deletion (publishes `user.deleted` so every service erases that user's data), RS256 signing
  keys exposed as JWKS, client-credentials tokens for service-to-service calls.
- **Data:** `app_user`, `invite`, `refresh_token`, `signing_key`, `service_client`.
- **API:** `POST /auth/register`, `POST /auth/login`, `POST /auth/refresh`, `POST /auth/logout`,
  `GET /users/me`, `DELETE /users/me`, `POST /invites`, `POST /oauth2/token` (client credentials),
  `GET /.well-known/jwks.json`.
- **Events out:** `user.registered`, `user.deleted`.

## profile-service

- **Responsibility:** the user's master profile. Search preferences (roles, cities, remote, levels,
  max posting age), CV bullets with stable IDs and tags, CV headers (education, contact, languages),
  base CVs (a named selection of bullets), company watchlist. Imports the v1 JSON seed format.
- **Data:** `preferences`, `bullet`, `cv_header`, `base_cv`, `base_cv_bullet`, `watchlist_entry`.
- **API:** CRUD under `/profiles/me/**`, `POST /profiles/me/import`.
- **Events out:** `profile.changed` (preferences or bullets changed; matching re-embeds and re-scores).
- **Events in:** `user.registered` (creates an empty profile), `user.deleted`.

## ingestion-service

- **Responsibility:** the posting catalog. Runs the source connectors ported from v1 (Greenhouse,
  Lever, Workable search and boards, Ashby, Remotive, Himalayas) and the Gmail alert reader, each on its
  own schedule and rate limit, respecting `robots.txt`. Normalizes to one schema, deduplicates by apply
  URL and content hash, enriches the description, detects the apply channel, resolves companies' ATS.
  Accepts manual postings (link or pasted text).
- **Data:** `company`, `source`, `source_run`, `posting`.
- **API:** `GET /postings` (search, filters, cursor pagination), `GET /postings/{id}`,
  `POST /postings/manual`, `GET /sources`, `POST /sources/{key}/run` (admin).
- **Events out:** `posting.ingested` (key = posting id; header `freshness=hot|backlog`),
  `posting.updated`, `posting.closed`.

## matching-service

- **Responsibility:** decides what each user should look at. For each new posting and each user:
  hard eligibility filters (location, level, age, job type), embedding similarity against the user's
  bullets in pgvector, learned-ranker score, LLM rerank of the top candidates with a one-line reason,
  band (hot, warm, backlog, deadline) and priority (fit × freshness decay). Re-scores when a profile
  changes. Records feedback (applied, skipped, saved) for the ranker. Semantic search over postings for
  the agent.
- **Data:** `posting_embedding`, `bullet_embedding`, `match`, `feedback`, `user_matching_profile`.
- **API:** `GET /matches` (by band, cursor), `GET /matches/{postingId}`, `POST /matches/{postingId}/feedback`,
  `GET /search/semantic?q=`, `GET /matches/stats`.
- **Events in:** `posting.ingested`, `posting.closed`, `profile.changed`, `user.deleted`.
- **Events out:** `match.scored` (key = user id), `feedback.recorded`.
- **Calls:** llm-gateway (embeddings, rerank), ranker-service (scores), profile-service (bullets),
  ingestion-service (posting text).

## tailoring-service

- **Responsibility:** prepares a one-page CV per strong match. The LLM returns bullet IDs and an order
  only; the no-invention validator rejects anything not traceable to the profile; Typst renders the PDF;
  a page-fit loop drops the lowest-ranked bullet until it fits; an ATS keyword report scores the result
  and every base CV.
- **Data:** `cv_version`, `ats_report`. PDFs in object storage under `cv/<userId>/<cvVersionId>.pdf`.
- **API:** `POST /cv-versions` (tailor on demand), `GET /cv-versions/{id}`, `GET /cv-versions/{id}/pdf`,
  `GET /ats/{postingId}` (base CV scores).
- **Events in:** `match.scored` (hot, or warm with fit ≥ 60), `user.deleted`.
- **Events out:** `cv.tailored`.

## application-service

- **Responsibility:** the application lifecycle as a state machine:
  `PROPOSED → APPROVED → SENT → (REPLIED | INTERVIEW | OFFER | REJECTED | GHOSTED)`, plus
  `APPLIED_MANUALLY` and `WITHDRAWN`. Enforces the daily cap and "approve before send". Sends email
  applications from the user's Gmail. Schedules follow-ups. Weekly stats by source and CV version.
- **Data:** `application`, `application_event` (append-only history), `follow_up`, `gmail_link`.
- **API:** `GET /applications`, `POST /applications` (propose), `POST /applications/{id}/approve`,
  `POST /applications/{id}/status`, `GET /applications/stats`.
- **Events in:** `cv.tailored` (attaches the CV to a proposal), `user.deleted`.
- **Events out:** `application.proposed`, `application.approved`, `application.sent`,
  `application.status-changed`.

## notification-service

- **Responsibility:** tells the user. Apply-now pushes (fit ≥ 85, age < 1 h, CV ready), warm batches
  every 3 hours, daily digest, follow-up reminders. Channels: ntfy, Telegram, email, Web Push, and a
  live Server-Sent Events stream for the open web app. Per-user quiet hours and channel preferences.
- **Data:** `channel_subscription`, `notification`, `digest_run`.
- **API:** `GET /notifications`, `POST /notifications/{id}/read`, `GET /notifications/stream` (SSE),
  CRUD `/channels`.
- **Events in:** `match.scored`, `cv.tailored`, `application.*`, `user.deleted`.

## llm-gateway

- **Responsibility:** the only service that talks to LLM providers. Provider registry with native
  adapters (OpenAI-compatible, Anthropic Messages, Google Gemini, Cohere, Ollama), model catalog with
  prices and capabilities, routing by task profile (`fast`, `smart`, `cheap`, `local`, `embedding`),
  ordered fallback on errors and rate limits, circuit breaker per provider, per-user and global daily
  budgets, usage ledger with token counts and cost, response cache for deterministic calls, streaming.
- **Data:** `usage_record`, `budget`, `provider_health`.
- **API (internal):** `POST /v1/chat` (optionally streamed), `POST /v1/embeddings`, `GET /v1/models`,
  `GET /v1/usage` (per user).

## agent-service

- **Responsibility:** the JobRadar copilot. A tool-using agent loop over the LLM gateway, with tools
  that call the other services on the user's behalf (search postings, explain a match, compare base
  CVs, tailor a CV, draft a cover email, propose an application, interview prep). Streams answers over
  SSE. Keeps conversations and a trace of every agent step. Prompts are versioned files. Any tool that
  would act in the user's name is "propose only": it creates something the user approves in the UI.
- **Data:** `conversation`, `message`, `agent_run`, `agent_step`.
- **API:** `POST /conversations`, `GET /conversations`, `POST /conversations/{id}/messages` (SSE),
  `GET /conversations/{id}`, `GET /tools`.

## ranker-service (Python)

- **Responsibility:** a learned ranker. A small PyTorch model scores (user, posting) feature vectors;
  it is trained with a pairwise loss on the user's feedback (applied beats skipped), and falls back to a
  global model until a user has enough feedback. FastAPI serves `/score`; a training job runs nightly
  and on demand.
- **Data:** model artifacts in object storage, `training_run` in its own database.
- **Events in:** `feedback.recorded`.
