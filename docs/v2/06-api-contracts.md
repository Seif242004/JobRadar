# 06. API contracts

## Gateway routes

The web app only talks to the gateway. The gateway strips the `/api/<service>` prefix.

| Public path | Service | Auth |
| --- | --- | --- |
| `/api/auth/**` | identity-service `/auth/**` | public (rate limited by IP) |
| `/api/users/**`, `/api/invites/**` | identity-service | JWT |
| `/api/admin/**` | identity-service | JWT with ADMIN (`GET /admin/overview`, `GET /admin/people?q=`; read-only) |
| `/api/profile/**` | profile-service `/profiles/**` | JWT |
| `/api/postings/**`, `/api/sources/**` | ingestion-service | JWT (`POST /sources/*/run`, `PUT /sources/*/paused` and `GET /sources/stats` need ADMIN) |
| `/api/matches/**`, `/api/search/**` | matching-service | JWT |
| `/api/cv/**`, `/api/ats/**` | tailoring-service `/cv-versions/**`, `/ats/**` | JWT |
| `/api/cv-plan`, `/api/cv-render` | tailoring-service `/cv-plan` (AI plan for a CV the browser holds), `/cv-render` (draws such a CV as a PDF; stores nothing) | JWT |
| `/api/cv-line` | tailoring-service `/cv-line` (up to three AI wordings of one CV line, no fact added; stores nothing; 503 with no AI model) | JWT |
| `/api/cold-email` | tailoring-service `/cold-email` (AI draft of a cold e-mail about one job from a CV the browser holds; sends and stores nothing; 503 with no AI model) | JWT |
| `/api/applications/**` | application-service | JWT |
| `/api/notifications/**`, `/api/channels/**` | notification-service | JWT |
| `/api/agent/**` | agent-service `/conversations/**`, `/tools` | JWT |
| `/api/llm/usage` | llm-gateway `/v1/usage` | JWT (only the caller's own usage) |

`llm-gateway` and `ranker-service` have no public route; they accept only service tokens
(`scope=internal`).

## Conventions

- **Resources and verbs:** nouns, plural, `kebab-case`. `POST` creates, `PUT` replaces, `PATCH` with
  JSON Merge Patch updates, `DELETE` removes. Actions that are not CRUD are sub-resources
  (`POST /applications/{id}/approve`).
- **Identity:** the user is always the JWT subject. No endpoint takes a `userId` parameter for the
  caller's own data; `/me` is the alias.
- **Pagination:** cursor based: `?limit=20&cursor=<opaque>`; responses carry
  `{"items": [...], "nextCursor": "..."}`. Cursors encode `(sort key, id)` so new postings arriving
  mid-scroll never shift a page.
- **Times:** ISO 8601 UTC (`2026-12-16T00:01:12Z`). Durations in minutes as integers where the UI
  needs them (`ageMinutes`).
- **Errors:** RFC 9457 `application/problem+json` with a stable `type` URI, `title`, `status`,
  `detail`, `instance`, and `errors[]` for validation failures:

  ```json
  {
    "type": "https://jobradar.dev/problems/daily-cap-reached",
    "title": "Daily application cap reached",
    "status": 409,
    "detail": "You have sent 10 applications today; the cap resets at 00:00 Africa/Cairo.",
    "instance": "/applications/0193.../approve"
  }
  ```
- **Idempotency:** `POST` endpoints that cause side effects (`approve`, `manual posting`, `tailor`)
  accept an `Idempotency-Key` header; a replay within 24 hours returns the first response.
- **Versioning:** the URL has no version. Breaking changes get a new media type
  (`application/vnd.jobradar.v2+json`) served alongside the old one. Internal APIs (`llm-gateway`)
  are versioned in the path (`/v1`).
- **Streaming:** chat and live notifications use Server-Sent Events (`text/event-stream`) with typed
  events (`token`, `tool_call`, `tool_result`, `done`, `error`).
- **Kept answers:** `GET /matches`, `/matches/stats` and `/matches/facets` carry a weak `ETag` and
  `Cache-Control: private, no-cache`, so a browser keeps the last answer and gets an empty 304 while
  nothing changed. The tag covers the user, the query, a one-row stamp from the database and a
  15-minute step, since ages and bands move with the clock alone.
- **Opening the app (lite only):** `GET /api/opening?parts=&days=&seen=` answers what the first screen needs
  (name, profile, sources, notifications, matches with their counts) in one request instead of six. Each
  part is byte for byte what its own endpoint answers. `seen` is the matches tag from last time; if it still
  holds, that part is only the tag. A part that fails is left out and the web app asks for it on its own, as
  it does when the server has no such endpoint. `POST /api/auth/refresh?parts=...` renews the session and answers
  the same under `opening`, so someone who comes back waits for one request instead of two. Without `days` the
  person's own age limit is used and named as `matchesDays`.
- **Busy server (lite only):** at most 12 short requests are worked on at once and the rest wait in order,
  those opening the app (`/auth/*`, `/opening`) first; every 4th place goes to the others.
  When 200 wait or one waited 20 seconds the answer is 503 with `X-JobRadar-Busy: true` and `Retry-After`;
  the web app retries quietly. At most 150 live notification streams are open at once; without one the bell
  is refreshed every few minutes.
- **Documentation:** every service publishes OpenAPI 3.1 at `/v3/api-docs`; the gateway aggregates
  them under `/api/docs` with Swagger UI in non-production profiles. CI fails if a controller change
  breaks the committed spec without a version bump (`openapi-diff`).

## Service-to-service calls

Declarative HTTP interfaces (`@HttpExchange`) on `RestClient`, with:

- the caller's JWT propagated when acting for a user, or a client-credentials token
  (`scope=internal`) for background work;
- timeouts (connect 1 s, read 5 s, LLM calls 60 s);
- Resilience4j retry (idempotent GETs only) and a circuit breaker per downstream.
