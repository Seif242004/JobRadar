# 16 · Internal APIs (service-to-service contracts)

Events carry *that* something happened; these synchronous calls fetch *what* it is.
All endpoints below are called from inside the cluster at `http://<service>:<port>`.
`/internal/**` paths need a client-credentials token with scope `internal`; paths
marked **user** take the end user's JWT (forwarded by the caller) and scope by its subject.
JSON field names are camelCase; times are ISO-8601 UTC; IDs are UUID strings.

## profile-service (8082)

`GET /internal/profiles/{userId}` → the full profile used by matching, tailoring and the agent.

```json
{
  "userId": "…",
  "header": {"fullName": "…", "headline": "…", "email": "…", "phone": "…", "location": "Cairo, Egypt",
             "links": [{"label": "GitHub", "url": "…"}],
             "education": [{"school": "…", "degree": "…", "start": "2021", "end": "2026", "details": "…"}],
             "languages": ["Arabic (native)", "English (fluent)"]},
  "preferences": {"roles": ["Backend Engineer"], "levels": ["INTERN", "JUNIOR"], "cities": ["Cairo"],
                  "remote": ["REMOTE", "HYBRID", "ONSITE"], "jobTypes": ["FULL_TIME", "INTERNSHIP"],
                  "maxPostingAgeDays": 21, "excludeKeywords": ["senior"], "timezone": "Africa/Cairo",
                  "dailyApplicationCap": 10},
  "bullets": [{"id": "…", "section": "EXPERIENCE", "group": "Acme — Backend Intern", "text": "…",
               "tags": ["java", "spring"], "skills": ["Java", "Spring Boot"], "metrics": ["40%"], "priority": 3}],
  "baseCvs": [{"id": "…", "name": "Backend", "trackId": "…", "bulletIds": ["…"]}],
  "tracks": [{"id": "…", "name": "Backend", "roles": ["Backend Engineer"], "keywords": ["java"], "baseCvId": "…"}],
  "watchlist": [{"companyName": "…", "careersUrl": "…"}]
}
```

**user** `GET /profiles/me` returns the same shape for the caller.

## ingestion-service (8083)

`GET /internal/postings/{id}` and `POST /internal/postings/batch` (`{"ids": [...]}` → `{"items": [...]}`):

```json
{
  "id": "…", "source": "greenhouse", "externalId": "…", "companyName": "…", "title": "…",
  "location": "Cairo, Egypt", "remotePolicy": "HYBRID", "level": "JUNIOR", "jobType": "FULL_TIME",
  "description": "plain text", "applyUrl": "…", "applyChannel": "ATS", "applyEmail": null,
  "postedAt": "…", "firstSeenAt": "…", "closedAt": null, "deadline": null,
  "trust": {"score": 0.92, "flags": []}
}
```

## matching-service (8084)

**user** `GET /search/semantic?q=&limit=` → `{"items": [{"postingId", "title", "companyName", "similarity"}]}`
**user** `GET /matches/{postingId}` → the match with its explanation (score blend, reason, band, ineligible reason), `trackId` and the
`features` object scored by the ranker.
`GET /internal/matches/{userId}/{postingId}` → same as above for background callers.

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
Errors: `429 budget-exhausted`, `503 no-provider-available`, `400 invalid-request`.

## ranker-service (8090, Python)

`POST /score`

```json
{"userId": "…", "items": [{"postingId": "…", "features": {
  "embeddingFit": 0.0, "bestBulletSimilarity": 0.0, "titleRoleMatch": 0.0, "levelMatch": 0.0,
  "locationMatch": 0.0, "watchlisted": 0.0, "sourcePrior": 0.0, "ageHours": 0.0,
  "descriptionLength": 0.0, "llmFit": null}}]}
```

→ `{"model": "global-v3|user-…", "scores": [{"postingId": "…", "score": 0.0}]}` with `score` in [0, 1].
`POST /train` `{"userId": null}` trains the global model (or one user's). `GET /healthz`.
Feedback arrives from Kafka (`jobradar.feedback.v1`); the event is thin, so the ranker fetches the
feature vector that was shown from matching's `GET /internal/matches/{userId}/{postingId}` (the
`features` object stored on the match) and keeps the pair in its own training table.

## tailoring-service (8085)

**user** `POST /cv-versions` `{"postingId": "…", "baseCvId": null}` → `{"id", "postingId", "bulletIds", "atsScore", "pdfUrl", "status"}`.
`GET /internal/cv-versions/{id}/pdf` → `application/pdf` (used by application-service to attach the CV).
**user** `GET /ats/{postingId}` → `{"postingId", "results": [{"baseCvId", "name", "score", "missingKeywords": []}]}`.

## application-service (8086)

**user** `POST /applications` `{"postingId", "cvVersionId", "channel", "coverNote"}` creates a `PROPOSED`
application. Approval only happens through `POST /applications/{id}/approve` from the web app.
