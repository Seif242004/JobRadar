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

Common to all Java services: Java 21, Spring Boot 4.2, virtual threads on, `/actuator/health/{liveness,readiness}`,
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
  account deletion (publishes `user.deleted` so every service erases that user's data), ES256 signing
  keys exposed as JWKS, client-credentials tokens for service-to-service calls.
- **Data:** `app_user`, `invite`, `refresh_token`, `signing_key`, `service_client`.
- **API:** `POST /auth/register`, `POST /auth/login`, `POST /auth/refresh`, `POST /auth/logout`,
  `GET /users/me`, `DELETE /users/me`, `POST /users/me/password`, `POST /invites`, `GET /invites`, `DELETE /invites/{code}`, `POST /oauth2/token` (client credentials),
  `GET /.well-known/jwks.json`.
- **Events out:** `user.registered`, `user.deleted`.

## profile-service

- **Responsibility:** the user's master profile. Search preferences (roles, cities, remote, levels,
  max posting age), **job tracks** (several targets at once, such as Backend and AI, each with its own
  roles, keywords and base CV), CV bullets with stable IDs and tags, CV headers (education, contact,
  languages), base CVs (a named selection of bullets), company watchlist. Imports the v1 JSON seed
  format.
- **Draft bullets.** Nothing enters the master profile without the user confirming it. Three producers
  create `bullet_draft` rows: the conversational CV builder (agent tool `save_bullet_drafts`), PDF
  upload (PDFBox extracts the text, llm-gateway structures it into drafts with a JSON schema, the PDF
  is discarded after parsing) and manual entry. Confirming a draft turns it into a `bullet`.
- **CV improvement suggestions.** Per-bullet rewrites stored as `cv_suggestion` (before, after,
  rationale). The service, not the model, computes the "no invention" flags by diffing the rewrite
  against the user's own profile: `NEW_SKILL` (a skill that appears nowhere in the profile),
  `NEW_NUMBER` (a figure absent from the original bullet), `NEW_ENTITY` (an employer, school or product
  not in the profile). The user accepts or rejects each change; nothing is applied in bulk.
- **Data:** `preferences`, `track`, `bullet`, `bullet_draft`, `cv_suggestion`, `cv_header`,
  `base_cv`, `base_cv_bullet`, `watchlist_entry`.
- **API:** CRUD under `/profiles/me/**`, `POST /profiles/me/import` (v1 seed JSON),
  `POST /profiles/me/imports/pdf`, `POST /profiles/me/bullets/batch` (up to 200 lines, one
  event), `GET|POST /profiles/me/drafts`, `POST /profiles/me/drafts/{id}/confirm`,
  `GET|POST /profiles/me/suggestions`, `POST /profiles/me/suggestions/{id}/{accept|reject}`,
  CRUD `/profiles/me/tracks`.
- **Events out:** `profile.changed` (preferences, tracks, bullets, base CVs or header changed;
  matching re-embeds and re-scores). Drafts and pending suggestions publish nothing.
- **Events in:** `user.registered` (creates an empty profile), `user.deleted`.
- **Calls:** llm-gateway (PDF structuring only).

## ingestion-service

- **Responsibility:** the posting catalog. Runs the source connectors ported from v1 (Greenhouse,
  Lever, Workable search and boards, Ashby, Remotive, Himalayas) and the Gmail alert reader, each on its
  own schedule and rate limit, respecting `robots.txt`. Normalizes to one schema, deduplicates by apply
  URL and content hash, enriches the description, detects the apply channel, resolves companies' ATS.
  Accepts manual postings (link or pasted text).
- **Trust scoring.** Every posting gets a `trust` score in [0, 1] and readable flags from deterministic
  rules (`TrustScorer`, English and Arabic patterns). The score starts at 1 and each flag subtracts
  its configured weight: `PAY_TO_APPLY` (registration, training or interview fees, deposits),
  `MLM` ("be your own boss"), `CONTACT_ONLY_WHATSAPP_OR_TELEGRAM`, `FREE_EMAIL_DOMAIN_FOR_COMPANY`,
  `UNREALISTIC_PAY` (far above market for the level, or quoted per day), `NO_COMPANY` (none or
  "Confidential"), `VAGUE_DESCRIPTION`, `SUSPICIOUS_URL` (shorteners, raw IPs, look-alike hosts).
  Below 0.4 the posting also gets `LOW_TRUST`: it is stored and served but marked, and matching
  treats it as ineligible with the flags as the reason.
- **Data:** `company`, `source`, `source_run`, `posting` (with `trust_score`, `trust_flags`).
- **API:** `GET /postings` (search, filters, cursor pagination), `GET /postings/{id}`,
  `POST /postings/manual`, `GET /sources` (with a `health` per source), `POST /sources/track` (any user: track a careers page), `POST /sources/{key}/run` and
  `PUT /sources/{key}/paused` (admin).
- **Events out:** `posting.ingested` (key = posting id; header `freshness=hot|backlog`),
  `posting.updated`, `posting.closed`.

## matching-service

- **Responsibility:** decides what each user should look at. For each new posting and each user:
  hard eligibility filters (location, level, age, job type, trust score), the best-fitting job track,
  embedding similarity against the user's
  bullets in pgvector, learned-ranker score, LLM rerank of the top candidates with a one-line reason,
  band (hot, warm, backlog, deadline) and priority (fit × freshness decay). Re-scores when a profile
  changes. Records feedback (applied, skipped, saved) for the ranker. Semantic search over postings for
  the agent.
- **Data:** `posting_embedding`, `bullet_embedding`, `match`, `feedback`, `user_matching_profile`.
- **API:** `GET /matches` (by band, track, text, country, remote, job kind, level, field, company,
  date posted, open to students and published pay; `saved`, `hidden`; `sort=BEST|NEWEST|CLOSING`; cursor), `GET /matches/facets` (counts per filter value), `GET /matches/{postingId}`, `POST /matches/{postingId}/feedback`,
  `GET /search/semantic?q=`, `GET /matches/stats`.
- **Events in:** `posting.ingested`, `posting.closed`, `profile.changed`, `user.deleted`.
- **Events out:** `match.scored` (key = user id), `feedback.recorded`, `match.saved-closing` (once per saved job
  whose deadline is within 48 hours).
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
  `APPLIED_MANUALLY` and `WITHDRAWN` (a skipped proposal is `WITHDRAWN` with note `skipped`).
  Enforces the daily cap and "approve before send". Sends email applications from the user's own Gmail.
  Schedules follow-ups.
- **Review queue.** When a CV is tailored for an eligible match, the service creates a `PROPOSED`
  application with the CV attached. The web app shows these as a queue the user clears with one tap
  per item (approve, skip, later) or a bulk approve of the items they ticked. There is no auto-apply
  mode: every send traces back to an approval by that user (guardrail 3).
- **Outcome analytics.** Weekly stats by source, track and CV version, and the share of sent
  applications that reached `INTERVIEW` within N days (default 20), computed from
  `application_event` history, never estimated.
- **Data:** `application`, `application_event` (append-only history), `follow_up`, `gmail_link`.
- **API:** `GET /applications` (filter by status; `?status=PROPOSED` is the review queue;
  `?postingId=` returns the one for a posting), `POST /applications` (propose),
  `POST /applications/applied` ("I applied on the site": creates or moves the application to
  `APPLIED_MANUALLY` and schedules the follow-up, safe to repeat), `POST /applications/{id}/approve`, `POST /applications/approve-batch`,
  `POST /applications/{id}/skip`, `POST /applications/{id}/status`, `GET /applications/stats`,
  `PUT /applications/{id}/notes`, `PUT /applications/{id}/interview`, `PUT /applications/{id}/applied-on`, `POST /applications/{id}/undo` (the user's
  last change), `POST /applications/follow-ups/{id}/snooze`.
- **Events in:** `cv.tailored` (creates or updates a proposal), `user.deleted`.
- **Events out:** `application.proposed`, `application.approved`, `application.sent`,
  `application.status-changed`, `application.interview-soon` (once per planned time, within a day of it).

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
  CVs, tailor a CV, draft a cover email, propose an application, interview prep), plus the
  conversational CV builder: a short guided Q&A that turns the user's answers into draft bullets the
  user confirms, and CV improvement suggestions. Streams answers over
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
