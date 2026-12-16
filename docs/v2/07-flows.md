# 07. Flows

Sequence diagrams for the journeys an interviewer is most likely to ask about. Solid arrows are
synchronous HTTP; arrows through `Kafka` are events published with the transactional outbox
([ADR 0003](adr/0003-kafka-with-modulith-outbox.md)). Paths are the service-side paths (the gateway
strips `/api/<service>`, see [06](06-api-contracts.md)); internal shapes are in [16](16-internal-apis.md).

## 1. Sign-up with an invite

```mermaid
sequenceDiagram
  actor A as Admin (Seif)
  actor U as Friend
  participant W as web
  participant G as gateway
  participant I as identity
  participant K as Kafka
  participant P as profile
  participant N as notification
  A->>G: POST /api/invites {email?}
  G->>I: POST /invites (JWT, role ADMIN)
  I-->>A: 201 {code, expiresAt} (shared out of band)
  U->>W: open /join?invite={code}
  W->>G: POST /api/auth/register {inviteCode, email, password, displayName}
  Note over G: IP rate limit (5/min), no JWT needed
  G->>I: POST /auth/register
  I->>I: tx: check invite unused, unexpired, email matches if bound<br/>hash password, insert app_user, mark invite used,<br/>outbox user.registered
  I-->>W: 201 {accessToken (RS256, 15 min), refreshToken, expiresIn}<br/>Cache-Control no-store
  I--)K: user.registered {userId, email, displayName}
  K--)P: create empty profile and default track
  K--)N: create in-app channel subscription
  W->>W: access token in memory, refresh token stored, route to /welcome
```

The invite is consumed in the same transaction that creates the user, so one code cannot create two
accounts under a race (unique `used_by`, row lock on the invite).

## 2. Onboarding: PDF upload to confirmed bullets

```mermaid
sequenceDiagram
  actor U as User
  participant W as web (wizard)
  participant P as profile
  participant L as llm-gateway
  participant K as Kafka
  participant M as matching
  U->>W: step 1 tracks and preferences
  W->>P: PUT /profiles/me/preferences, POST /profiles/me/tracks
  U->>W: step 2 upload CV.pdf
  W->>P: POST /profiles/me/imports/pdf (multipart, max 5 MB)
  P->>P: check magic bytes, PDFBox text extraction in memory
  P->>L: POST /v1/chat {profile: fast, purpose: cv-import,<br/>responseFormat: json_schema(drafts)}
  L-->>P: drafts [{section, entrySlug, text, skills, metrics, sourceExcerpt}]
  P->>P: flag NEW_NUMBER / NEW_SKILL if absent from sourceExcerpt<br/>insert bullet_draft (PENDING), discard PDF bytes
  P-->>W: 201 {drafts, header}
  U->>W: step 3 edit, confirm or reject each draft
  W->>P: POST /profiles/me/drafts/{id}/confirm (per draft)
  P->>P: tx: insert bullet, draft CONFIRMED, outbox profile.changed(BULLETS)
  P--)K: profile.changed
  K--)M: re-embed bullets, re-score postings from the last 14 days
  U->>W: step 4 channels, step 5 connect Gmail (optional)
```

The chat path (step 2b) is the same from `bullet_draft` onwards: the agent's `save_bullet_drafts`
tool writes drafts with `origin = INTERVIEW` ([08](08-ai-agent.md#cv-builder-mode)).

## 3. Posting to notification

```mermaid
sequenceDiagram
  participant S as Source (Greenhouse board)
  participant IN as ingestion
  participant K as Kafka
  participant M as matching
  participant L as llm-gateway
  participant R as ranker
  participant T as tailoring
  participant AP as application
  participant N as notification
  IN->>S: GET board (scheduler tick, rate limited, robots.txt)
  IN->>IN: normalize, dedupe (apply URL, content hash), trust score<br/>tx: insert posting + outbox posting.ingested(freshness=HOT)
  IN--)K: posting.ingested (key postingId)
  K--)M: consume (skip if eventId in processed_event)
  M->>IN: GET /internal/postings/{id}
  M->>L: POST /v1/embeddings (cached by text hash)
  loop each active user (projection of preferences)
    M->>M: hard filters (level, location, age, type, trust ≥ 0.4), best track
    M->>M: pgvector: mean cosine to 5 nearest bullets → embedding fit
    M->>R: POST /score {features}
    opt embedding fit ≥ 55
      M->>L: POST /v1/chat {profile: fast, purpose: rerank}
    end
    M->>M: tx: upsert match (fit, band, priority, features) + outbox match.scored
  end
  M--)K: match.scored (key userId)
  K--)T: band HOT, or WARM with fit ≥ 60
  T->>T: select bullets (LLM, IDs only) → validator → Typst → page-fit → S3
  T--)K: cv.tailored
  K--)AP: create PROPOSED application with cvVersionId
  K--)N: keep match.scored, then on cv.tailored with fit ≥ 85 and age < 1 h, Apply-now push
  N-->>N: ntfy / Telegram / Web Push + SSE event to open tabs
```

Target: under five minutes from the source publishing to the push (goal 1 in [01](01-vision-and-scope.md)).
Every hop carries `traceparent`, so the whole chain is one trace in Tempo.

## 4. Review queue: approve and send through Gmail

```mermaid
sequenceDiagram
  actor U as User
  participant W as web (review queue)
  participant AP as application
  participant T as tailoring
  participant SS as Secret store
  participant GM as Gmail API
  participant K as Kafka
  W->>AP: GET /applications?status=PROPOSED
  U->>W: tick 3 items, "Approve 3"
  W->>AP: POST /applications/approve-batch {ids} + Idempotency-Key
  AP->>AP: per id, one tx each: owner check, status PROPOSED,<br/>daily cap (Africa/Cairo day), → APPROVED, event row,<br/>outbox application.approved
  AP-->>W: 200 {results: [{id, APPROVED}, {id, APPROVED}, {id, CAP_REACHED}]}
  AP--)K: application.approved ×2
  Note over AP: sender runs after commit (Modulith listener)
  AP->>T: GET /internal/cv-versions/{id}/pdf (service token)
  AP->>SS: read Gmail refresh token by gmail_link.token_ref
  AP->>GM: users.messages.send (MIME, PDF, header X-JobRadar-Application-Id)
  GM-->>AP: 200 {id}
  AP->>AP: tx: → SENT, store Gmail message id, follow_up_at = +8 d,<br/>outbox application.sent
  AP--)K: application.sent
```

Gmail's send is not idempotent. Before a retry after a timeout, the sender searches the user's Sent
mail for the `X-JobRadar-Application-Id` header, so an uncertain send is never duplicated. Postings
whose channel is `WEB`, `ATS` or `GOOGLE_FORM` are never submitted by JobRadar: approval opens the
apply link with the tailored CV ready, and the user marks the application `APPLIED_MANUALLY`.

## 5. Feedback to ranker training

```mermaid
sequenceDiagram
  actor U as User
  participant M as matching
  participant K as Kafka
  participant R as ranker
  participant S3 as Object store
  U->>M: POST /matches/{postingId}/feedback {kind: SKIPPED}
  M->>M: tx: insert feedback + outbox feedback.recorded
  M--)K: feedback.recorded (key userId)
  K--)R: consume
  R->>M: GET /internal/matches/{userId}/{postingId} → features
  R->>R: insert labelled example
  Note over R: nightly 02:00 Africa/Cairo, or POST /train
  R->>R: build same-day pairs (applied ≻ skipped), train RankNet MLP<br/>users with ≥ 30 events get a personal model, else global
  R->>R: evaluate on held-out last 7 days (pairwise accuracy, NDCG@10)
  alt new model beats current
    R->>S3: put models/{scope}/{version}.pt
    R->>R: training_run PROMOTED, hot-swap in /score
  else
    R->>R: training_run REJECTED (current model stays)
  end
```

## 6. Agent chat turn with a tool call (SSE)

```mermaid
sequenceDiagram
  actor U as User
  participant W as web
  participant G as gateway
  participant A as agent
  participant L as llm-gateway
  participant M as matching
  U->>W: "Which of today's postings fit my backend track?"
  W->>G: POST /api/agent/conversations/{id}/messages (Accept: text/event-stream)
  G->>A: forward (no response buffering, 120 s idle timeout)
  A->>A: persist user message, open agent_run, build prompt (system v3 + history)
  A->>L: POST /v1/chat/stream {profile: smart, tools}
  L-->>A: tool_call search_postings{query, filters}
  A-->>W: event: tool_call
  A->>A: validate args (JSON Schema), check tool allowed for user
  A->>M: GET /search/semantic?q=… (user's JWT)
  M-->>A: items
  A-->>W: event: tool_result (posting cards)
  A->>L: POST /v1/chat/stream (messages + tool result wrapped as data)
  loop tokens
    L-->>A: token
    A-->>W: event: token
  end
  A->>A: persist assistant message, agent_steps, run usage
  A-->>W: event: done {runId, usage}
```

If the client disconnects, the run finishes and is persisted; reopening the conversation shows the
answer. At most 8 steps per turn ([08](08-ai-agent.md)).

## 7. Account deletion fan-out

```mermaid
sequenceDiagram
  actor U as User
  participant G as gateway
  participant I as identity
  participant RD as Redis
  participant K as Kafka
  participant X as every service with user data
  U->>G: DELETE /api/users/me {password}
  G->>I: DELETE /users/me
  I->>I: tx: verify password, status DELETED, revoke refresh families,<br/>deletion_request row, outbox user.deleted
  I->>RD: SET revoked-user:{id} (TTL = access token lifetime)
  I-->>U: 202 Accepted, web app clears its tokens
  I--)K: user.deleted (key userId, compacted topic)
  K--)X: delete rows by user_id (idempotent)
  Note over X: tailoring deletes S3 PDFs, application revokes the Gmail grant<br/>and deletes the secret, llm-gateway deletes usage rows
  Note over I: nightly: re-publish user.deleted for requests < 7 days old,<br/>then hard-delete app_user
```

The gateway checks `revoked-user:{id}` so the still-valid access token dies at once. On the compacted
user topic, `user.deleted` becomes the latest value for the key, so compaction drops the earlier
`user.registered` with the email.

## 8. LLM fallback when a provider fails

```mermaid
sequenceDiagram
  participant C as caller (matching)
  participant L as llm-gateway
  participant P1 as Groq
  participant P2 as Gemini
  participant P3 as NVIDIA (free)
  C->>L: POST /v1/chat {profile: fast, purpose: rerank, userId}
  L->>L: candidates: groq, gemini, nvidia, ollama<br/>skip disabled, open circuit, missing capability, over budget
  L->>P1: chat
  P1-->>L: 429 rate limited
  L->>L: ledger attempt rate_limited, honour Retry-After in breaker
  L->>P2: chat
  P2--xL: timeout (20 s)
  L->>L: ledger attempt error, breaker failure count +1
  L->>P3: chat
  P3-->>L: 200
  L-->>C: 200 {provider: nvidia, attempts: [3 entries]}
  Note over C,L: all candidates fail → 503 no-provider-available:<br/>matching keeps the embedding + ranker score and marks reason "AI rerank unavailable"
```

A `400` from a provider is not retried on another one (the request itself is wrong). A spent budget
narrows the candidates to free ones before any call is made.
