# 16 · Internal APIs (service-to-service contracts)

Events carry *that* something happened; these synchronous calls fetch *what* it is.
All endpoints below are called from inside the cluster at `http://<service>:<port>`.
`/internal/**` paths, llm-gateway's `/v1/**` (except `GET /v1/usage`) and the ranker's `/score`
need a client-credentials token with scope `internal`; a user's JWT gets `403`. Callers therefore
set the service token themselves on those clients, even when the call happens inside a user's
request (the starter's interceptor would otherwise forward the user's token). Paths marked **user**
take the end user's JWT (forwarded by the caller) and scope by its subject.
JSON field names are camelCase; times are ISO-8601 UTC; IDs are UUID strings. Consumers ignore
fields they do not know.

Each producer pins its real response in a contract fixture that its own tests compare against, and
each consumer's client tests parse that same file:
`services/<producer>/src/test/resources/contracts/*.json` (the ranker's are in
`services/ranker-service/tests/contracts/`). Change the fixture and the shape together.

## profile-service (8082)

`GET /internal/profiles/{userId}` → the full profile used by matching, tailoring, application-service
and the agent (fixture: `profile-service/…/contracts/internal-profile.json`).

```json
{
  "userId": "…",
  "header": {"fullName": "…", "headline": "…", "email": "…", "phone": "…", "location": "Cairo, Egypt",
             "links": [{"label": "GitHub", "url": "…"}],
             "education": [{"school": "…", "degree": "…", "start": "2021", "end": "2026", "details": "…"}],
             "languages": ["Arabic (native)", "English (fluent)"],
             "groups": [{"name": "Acme — Backend Intern", "dates": "Jun 2025 – Sep 2025", "subtitle": "…"}]},
  "preferences": {"roles": ["Backend Engineer"], "levels": ["INTERN", "JUNIOR"], "cities": ["Cairo"],
                  "remote": ["REMOTE", "HYBRID", "ONSITE"], "jobTypes": ["FULL_TIME", "INTERNSHIP"],
                  "maxPostingAgeDays": 21, "excludeKeywords": ["senior"], "timezone": "Africa/Cairo",
                  "dailyApplicationCap": 10, "onboardingCompletedAt": "…", "fields": ["TECH"]},
  "bullets": [{"id": "…", "section": "EXPERIENCE", "group": "Acme — Backend Intern", "text": "…",
               "tags": ["java", "spring"], "skills": ["Java", "Spring Boot"], "metrics": ["40%"], "priority": 3,
               "position": 0, "status": "ACTIVE", "source": "MANUAL", "updatedAt": "…"}],
  "baseCvs": [{"id": "…", "name": "Backend", "trackId": "…", "bulletIds": ["…"]}],
  "tracks": [{"id": "…", "name": "Backend", "roles": ["Backend Engineer"], "keywords": ["java"], "baseCvId": "…",
              "active": true}],
  "watchlist": [{"id": "…", "companyName": "…", "careersUrl": "…", "notes": null}],
  "updatedAt": "…"
}
```

The internal variant carries only `ACTIVE` bullets (base CVs list only those). Paused tracks are
listed with `"active": false`; matching and tailoring skip them.
`404` when the user has no profile.

`POST /internal/profiles/{userId}/bullets/drafts` `{"bullets": [{"section", "group", "text", …}]}` →
`201` with the created `DRAFT` bullets (source `AGENT`), and
`POST /internal/profiles/{userId}/suggestions` `{"items": [{"bulletId" | "section"+"group", "proposedText",
"rationale"}], "createdBy": "AGENT"}` → `201` with the suggestions. Both wait for the user (agent-service).

**user** `GET /profiles/me` returns the same shape for the caller (all bullets, any status).

## ingestion-service (8083)

`GET /internal/postings/{id}` and `POST /internal/postings/batch` (`{"ids": [...]}`, at most 200 →
`{"items": [...]}` in the order asked, unknown ids left out) (fixture:
`ingestion-service/…/contracts/internal-posting.json`):

```json
{
  "id": "…", "source": "greenhouse", "externalId": "…", "companyName": "…", "title": "…",
  "location": "Cairo, Egypt", "remotePolicy": "HYBRID", "level": "JUNIOR", "jobType": "FULL_TIME",
  "description": "plain text", "applyUrl": "…", "sourceUrl": "…", "applyChannel": "ATS", "applyEmail": null,
  "postedAt": "…", "firstSeenAt": "…", "lastSeenAt": "…", "closedAt": null, "deadline": null,
  "trust": {"score": 0.92, "flags": [], "lowTrust": false},
  "contactEmails": ["careers@acme.com"]
}
```

`contactEmails` lists the addresses the posting publishes for applicants, the apply address first,
without no-reply, support or placeholder addresses, at most five.

`trust.lowTrust` is ingestion's verdict: true below the threshold (0.4) **and always for
`PAY_TO_APPLY`**, whatever the score. Consumers use it as given and do not recompute it from `score`;
matching treats a low-trust posting as ineligible with the flags as the reason. `flags` never contains
`LOW_TRUST` itself.

## matching-service (8084)

**user** `GET /search/semantic?q=&limit=` → `{"items": [{"postingId", "title", "companyName", "similarity"}]}`
**user** `GET /matches/{postingId}` → the match with its explanation (score blend, reason, band, ineligible reason) and `trackId`.
`GET /internal/matches/{userId}/{postingId}` → the same, plus the `features` object scored by the ranker
(the keys of `POST /score` below); the ranker reads it to train (fixture:
`matching-service/…/contracts/internal-match.json`).

## llm-gateway (8088)

Every call needs scope `internal` except `GET /v1/usage`, which takes the user's JWT and
returns only that user's usage.

`POST /v1/chat`

```json
{
  "profile": "smart",               // fast | smart | cheap | local | embedding, or "provider/model"
  "userId": "…",                    // optional; budgets and the ledger are per user
  "purpose": "agent",               // free text for the ledger: rerank, tailor, agent, email-draft…
  "messages": [{"role": "system|user|assistant|tool", "content": "…",
                "toolCalls": [{"id": "…", "name": "…", "arguments": {…}}], "toolCallId": "…"}],
  "tools": [{"name": "…", "description": "…", "parameters": {JSON Schema}}],
  "responseFormat": {"type": "text"} | {"type": "json_schema", "name": "…", "schema": {…}},
  "temperature": 0.2, "maxTokens": 1024
}
```

→

```json
{
  "id": "…", "provider": "groq", "model": "llama-3.3-70b-versatile",
  "message": {"role": "assistant", "content": "…", "toolCalls": [{"id": "…", "name": "…", "arguments": {…}}]},
  "finishReason": "stop|tool_calls|length",
  "usage": {"inputTokens": 0, "outputTokens": 0, "costUsd": 0.0},
  "attempts": [{"provider": "…", "model": "…", "outcome": "ok|rate_limited|error|skipped", "latencyMs": 0}],
  "cached": false
}
```

`POST /v1/chat/stream` — same body; `text/event-stream` with events `token` (`{"text"}`),
`tool_call` (`{"id","name","arguments"}`), `done` (the full response above, without streaming
duplication) and `error` (problem detail).

`POST /v1/embeddings` `{"profile": "embedding", "userId": "…", "inputs": ["…"], "dimensions": 1024}` →
`{"provider", "model", "dimensions": 1024, "vectors": [[…]], "usage": {…}}`. Vectors are always
returned with exactly `dimensions` floats (truncated or zero-padded and L2-normalised), so every
pgvector column in the system is `vector(1024)`.

`GET /v1/models` → providers, their enabled state, models and capabilities.
Errors: `429 budget-exhausted`, `503 no-model-set-up` (no provider of the route has a key),
`503 no-provider-available` (the models that were asked failed), `400 invalid-request`.

## ranker-service (8090, Python)

`POST /score`

```json
{"userId": "…", "items": [{"postingId": "…", "features": {
  "embeddingFit": 0.0, "bestBulletSimilarity": 0.0, "titleRoleMatch": 0.0, "levelMatch": 0.0,
  "locationMatch": 0.0, "watchlisted": 0.0, "sourcePrior": 0.0, "ageHours": 0.0,
  "descriptionLength": 0.0, "llmFit": null}}]}
```

→ `{"model": "global-v3|user-…|heuristic-v1", "scores": [{"postingId": "…", "score": 0.0}]}` with `score` in [0, 1].
Needs scope `internal`. `ageHours` and `descriptionLength` must not be negative (`422`). Matching sends one
item per call (fixtures: `matching-service/…/contracts/score-request.json`,
`ranker-service/tests/contracts/score-response.json`).
`POST /train` `{"userId": null}` trains the global model (or one user's). `GET /healthz`.
Feedback arrives from Kafka (`jobradar.feedback.v1`); the event is thin, so the ranker fetches the
feature vector that was shown from matching's `GET /internal/matches/{userId}/{postingId}` (the
`features` object stored on the match) and keeps the pair in its own training table.

## tailoring-service (8085)

**user** `POST /cv-versions` `{"postingId": "…", "baseCvId": null}` → `{"id", "postingId", "bulletIds", "atsScore", "pdfUrl", "status"}`.
`GET /internal/cv-versions/{id}` → `{"id", "userId", "postingId", "baseCvId", "bulletIds", "atsScore", "status",
"pdfKey", "pdfUrl", "pageCount", "createdAt"}` (`pdfUrl` is the internal path below once the PDF is ready).
`GET /internal/cv-versions/{id}/pdf` → `application/pdf` (used by application-service to attach the CV).
**user** `GET /ats/{postingId}` → `{"postingId", "results": [{"baseCvId", "name", "score", "missingKeywords": []}]}`.

## application-service (8086)

**user** `POST /applications` `{"postingId", "cvVersionId", "channel", "coverNote"}` creates a `PROPOSED`
application. agent-service sends the header `X-JobRadar-Proposed-By: agent`, which records the
proposal as the agent's (`proposedBy: AGENT`); without it the proposal is the user's.
Approval only happens through `POST /applications/{id}/approve` from the web app.
