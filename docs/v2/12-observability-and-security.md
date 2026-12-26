# 12. Observability and security

## Part 1: Observability

```mermaid
flowchart LR
  S[Spring services<br/>Micrometer + OTel] -->|OTLP traces| C[OTel Collector]
  PY[ranker<br/>OTel Python] -->|OTLP| C
  C --> T[Tempo]
  S -->|/actuator/prometheus| P[Prometheus]
  C -->|span metrics| P
  S -->|JSON stdout| A[Collector filelog / Alloy] --> L[Loki]
  T & P & L --> G[Grafana<br/>dashboards, alerts] -->|alerts| N[ntfy topic for the owner]
```

### Traces across HTTP and Kafka

- Every Java service uses `spring-boot-starter-opentelemetry`: Micrometer Observation creates spans
  for incoming HTTP, `RestClient` calls, JDBC and Kafka, and exports them over OTLP
  ([ADR 0010](adr/0010-opentelemetry-everywhere.md)).
- W3C `traceparent` flows in HTTP headers and in Kafka record headers (Spring Kafka observation on
  template and listeners), so a posting's path from connector to push is one trace.
- The outbox publishes after commit, on another thread. The starter captures the trace context when
  the event is recorded and restores it when externalizing; a publication resubmitted after a restart
  starts a new trace with a span link to the original.
- The gateway returns the trace ID in `X-Request-Id`, and every problem response includes it, so a
  user's screenshot of an error leads straight to the trace.
- Sampling: 100 % on the free VM (low traffic); a tail-sampling policy in the collector keeps all
  error and slow traces and 10 % of the rest when volume grows.

### Metrics

| Metric | Labels | Why |
| --- | --- | --- |
| `http_server_requests_seconds` | service, uri, status | RED per endpoint |
| `jobradar_postings_ingested_total`, `jobradar_source_run_errors_total` | source | source health |
| `jobradar_pipeline_latency_seconds` | stage (`match`, `cv`, `notify`) | time since `first_seen_at`: the freshness SLO |
| `jobradar_outbox_incomplete` | service | events stuck before Kafka |
| `kafka_consumergroup_lag` | group, topic | consumers falling behind |
| `jobradar_dlt_records_total` | topic | poison messages |
| `llm_tokens_total` | provider, model, purpose, direction (`in`/`out`) | token use |
| `llm_cost_usd_total` | provider, model, purpose | spend, from catalog prices |
| `llm_attempts_total` | provider, outcome (`ok`, `rate_limited`, `error`, `skipped`) | fallback behaviour |
| `llm_request_seconds`, `llm_circuit_open` | provider | latency, breaker state |
| `llm_budget_remaining_usd` | scope=`global` | budget headroom |
| `agent_tool_calls_total`, `agent_steps_per_run` | tool, outcome | agent behaviour |
| `ranker_model_info` | scope, version | which model is serving |

No metric has a `user_id` label (unbounded cardinality); per-user usage lives in the llm-gateway
ledger and is shown in Settings > Usage.

### Logs

JSON on stdout (Spring Boot structured logging, ECS format) with `trace_id`, `span_id`, `service`
and, for authenticated requests, a salted hash of the user ID instead of the ID or email. Never
logged: tokens, passwords, CV text, email bodies, LLM prompts and completions (the agent's own
`agent_step` table holds those, per user, deleted with the account). Retention 14 days in Loki.

### Dashboards (`deploy/observability/dashboards/`)

1. **Overview:** request rate, error rate, p95 latency per service; pod or container restarts.
2. **Freshness pipeline:** ingested per source, pipeline latency per stage, hot matches and pushes.
3. **Kafka:** lag per consumer group, DLT counts, outbox backlog.
4. **LLM:** tokens and cost by provider and purpose, fallback attempts, circuit states, cache hit rate.
5. **Agent:** runs, steps per run, tool error rate, first-token latency.
6. **Product:** applications funnel (proposed → approved → sent → interview), interviews within 20 days.

### SLOs and alerts

| SLO (28-day window) | Target |
| --- | --- |
| Freshness: eligible HOT matches pushed within 5 min of `first_seen_at` | 95 % |
| Availability: gateway responses that are not 5xx (429 excluded) | 99.5 % |
| Latency: `GET /api/matches` p95 | < 300 ms |
| Copilot first token p95 | < 4 s |

Alerts use multi-window burn rates (page-worthy: 14.4× over 1 h and 5 min; ticket: 6× over 6 h and
30 min) and go to the owner's ntfy topic. Plus symptom alerts: any record on a DLT; outbox
incomplete > 100 for 10 min; consumer lag > 1 000 for 10 min; a source failing 3 runs in a row; global
LLM budget > 80 %; every candidate of a route with an open circuit; VM disk > 80 %; TLS certificate
expiring in < 14 days; backup older than 26 h.

## Part 2: Security

### Authentication and tokens

- **Access tokens:** RS256 JWTs from identity-service, 15 minutes, claims `iss`, `aud`, `sub`
  (user ID), `roles`, `iat`, `exp`, `jti`, header `kid`. Gateway and every service validate them
  against `/.well-known/jwks.json` (defence in depth: a service reached without the gateway is still
  protected) ([ADR 0005](adr/0005-own-identity-service-with-jwt.md)).
- **Key rotation:** a new signing key every 90 days; the old public key stays in the JWKS until every
  token it signed has expired. Private keys are stored encrypted (AES-GCM, key-encryption key from the
  environment).
- **Checked signatures are remembered for 5 minutes** (`VerifiedTokens`): the gateway and each service check a
  token's RSA signature once, then only its expiry and issuer. A withdrawn key therefore stops working within
  5 minutes. Checking it on every request took over half of a small request's CPU time on the free deploy.
- **Refresh tokens:** 256-bit random, stored server-side only as a SHA-256 hash, returned in the
  response body with `Cache-Control: no-store`. Each use rotates the token within its `family_id`. If
  a token that was already replaced is presented again (theft, or a replay), the whole family is
  revoked and the user is told by email. Absolute lifetime 30 days. The web app keeps it in
  `localStorage` so a reload restores the session; the strict CSP below is the main defence against
  script that could read it. Planned hardening: deliver it as an `HttpOnly; Secure; SameSite=Strict`
  cookie scoped to `/api/auth`, so page script can never read it.
- **Passwords:** bcrypt at cost 10 (`JOBRADAR_PASSWORD_HASH_STRENGTH`; OWASP's minimum, 0.85 s on a tenth of a
  processor; an account moves to a new cost at its next sign-in), generic error messages,
  login throttled per IP and per account with exponential back-off.
- **Service tokens:** background work uses client-credentials tokens from `POST /oauth2/token`
  (`scope=internal`, 5 minutes, cached and refreshed by the starter's `ServiceTokenProvider`).
  `/internal/**` requires `SCOPE_internal`; llm-gateway and ranker accept nothing else.
- **Authorization:** the user is always the JWT subject; queries filter by it; an integration test
  per service asserts that user B gets `404` (not `403`) for user A's resources.

### Gateway hardening

Strips client-supplied `X-User-*` and untrusted `X-Forwarded-*`; body limits (1 MB JSON, 5 MB on the
PDF import route); timeouts per route; `actuator` and Swagger UI not routed in production; security
headers: `Strict-Transport-Security`, `Content-Security-Policy: default-src 'self'; connect-src 'self';
img-src 'self' data:; frame-ancestors 'none'`, `X-Content-Type-Options: nosniff`,
`Referrer-Policy: no-referrer`. CORS is enabled only for the Vite dev origin.

### Rate limits and budgets

| Scope | Limit |
| --- | --- |
| `/api/auth/**` | 5 requests/min per IP (Redis token bucket) |
| Authenticated API | 20 req/s per user, burst 40 |
| Copilot messages | 30 per hour per user |
| PDF import | 10 per day per user |
| LLM spend | per-user and global daily caps in llm-gateway ([08](08-ai-agent.md)) |
| Applications | daily cap per user (default 10) in application-service |

### Secrets and third-party access

- Provider keys exist only in llm-gateway's environment. Configuration and secrets handling is in
  [10](10-deployment.md#configuration-and-secrets); gitleaks blocks committed secrets.
- **Gmail.** Scopes: `gmail.send` to send approved applications and `gmail.readonly` for the alert
  reader, which the code restricts to the one `JobRadar` label (Gmail has no per-label scope, so this
  limit is ours, and is tested). Refresh tokens are encrypted in the secret store, referenced by
  `gmail_link.token_ref`, and revoked at Google on disconnect or account deletion. Practical limit:
  while the Google OAuth app stays in "Testing" (fine for under 100 invited users), Google expires its
  refresh tokens after 7 days, so users reconnect weekly; leaving Testing with a restricted scope
  needs Google's verification. The alert reader is therefore optional.

### Data minimisation and deletion

- Thin events carry IDs, not CV text or emails ([05](05-events.md)); the uploaded PDF is never
  stored; LLM prompts are not logged; `agent_step` payloads are truncated and kept 90 days.
- English CV data only, from the user. No scraping of personal profiles on job boards or social media.
- Account deletion fans out through `user.deleted`, is re-published for 7 days, and ends with a
  hard delete ([07](07-flows.md#7-account-deletion-fan-out)). Settings offers a JSON export first.

### Prompt-injection defences

Posting descriptions and alert emails are untrusted input that reaches the model.

1. Tool results are wrapped as quoted data with a delimiter and the system prompt says their content
   is never an instruction.
2. The agent has no tool that sends, approves, confirms, fetches a URL, or touches another user's
   data, so an injected "email this CV to X" has nothing to call ([08](08-ai-agent.md)).
3. Tool arguments are validated against JSON Schema and IDs are checked to belong to the user.
4. The chat renders Markdown with raw HTML disabled and remote images blocked, closing the
   "exfiltrate through an image URL" channel.
5. Planned: a trust flag for postings with instruction-like text (`ignore previous instructions`,
   system-prompt phrasing) that lowers their score like the scam flags do.
6. Everything the model writes for a CV goes through the no-invention validator or becomes a draft or
   suggestion with flags that the user must accept.

### STRIDE threat model

| Threat | Example | Mitigation |
| --- | --- | --- |
| **S**poofing | Forged JWT; client sends `X-User-Id` | RS256 + JWKS validated at gateway and service; headers stripped; invite-only sign-up |
| **S**poofing | Stolen refresh token | Rotation with reuse detection revokes the family; strict CSP; HttpOnly cookie as planned hardening |
| **T**ampering | Altering another user's application via ID guessing | Subject-scoped queries, UUIDv7 IDs, 404 on foreign IDs, tests per service |
| **T**ampering | Poisoned Kafka record | Kafka not exposed outside the network; schema-checked deserialization; DLT after retries |
| **R**epudiation | "I never approved that send" | Append-only `application_event` with actor, time and request ID; approval only via authenticated UI call |
| **I**nformation disclosure | Cross-user data in agent answers | Tools call services with the user's own JWT; eval scenarios assert no foreign data |
| **I**nformation disclosure | Secrets or CV text in logs | Redaction rules, no prompt logging, gitleaks, secrets only in env and secret store |
| **D**enial of service | Login brute force, LLM cost exhaustion | IP and account throttling; per-user budgets and caps; `maxSteps` per agent run |
| **D**enial of service | One slow provider stalls matching | Timeouts, circuit breakers, fallback, embedding-only degradation |
| **E**levation of privilege | User calls an ADMIN or `/internal` endpoint | Role and scope checks in the starter; internal routes not exposed by the gateway |
| **E**levation of privilege | Prompt injection makes the agent act | Propose-only tools, no send capability, schema-validated arguments |

### Static analysis findings that are accepted

CodeQL runs on every pull request. Findings are fixed, except the ones below, which are false
positives for this design. Each should be dismissed in code scanning with the reason given here, so a
new finding of the same kind still shows up for review.

| Finding | Where | Why it does not apply |
| --- | --- | --- |
| Disabled Spring CSRF protection | gateway, the starter's resource server, llm-gateway | No cookies are used: the access token travels in the `Authorization` header, which a browser never attaches to a cross-site request on its own. CSRF needs an ambient credential, and there is none. If a cookie is ever introduced (for example for refresh), CSRF protection must come back for that route. |
| User-controlled bypass of sensitive method | identity `ClientCredentialsGrant` | The flagged branch is the client-secret check itself: a token is issued only when authentication succeeds, which is the intended control. |
| User-controlled bypass of sensitive method | notification `ChannelRequest` | A null check on the optional Web Push keys; nothing sensitive is skipped. |

Fixed rather than accepted (December 2026): ciphertext sizes now use `Math.addExact`; the e-mail,
slug and number regexes were rewritten so they run in linear time on hostile input (each has a
timed test); model names are stripped of line breaks before they are logged.
