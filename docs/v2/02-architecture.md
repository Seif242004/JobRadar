# 02. Architecture

## System context

```mermaid
flowchart LR
  user([Job seeker<br/>web browser]) -->|HTTPS| JR[JobRadar]
  JR -->|reads public feeds| ATS[Greenhouse, Lever,<br/>Workable, Ashby,<br/>Remotive, Himalayas]
  JR -->|reads one label,<br/>sends approved mail| GM[Gmail API]
  JR -->|chat, embeddings| LLM[LLM providers<br/>OpenAI, Anthropic, Gemini,<br/>Mistral, Groq, NVIDIA,<br/>Ollama, ...]
  JR -->|push| PUSH[ntfy / Telegram /<br/>Web Push / email]
```

## Containers

```mermaid
flowchart TB
  subgraph Edge
    WEB[web<br/>React SPA]
    GW[gateway<br/>Spring Cloud Gateway]
  end

  subgraph Core services
    ID[identity-service]
    PR[profile-service]
    IN[ingestion-service]
    MA[matching-service]
    TA[tailoring-service]
    AP[application-service]
    NO[notification-service]
  end

  subgraph AI
    AG[agent-service]
    LG[llm-gateway]
    RK[ranker-service<br/>Python, PyTorch]
  end

  subgraph Platform
    K[(Kafka)]
    PG[(PostgreSQL 17<br/>+ pgvector<br/>one database per service)]
    RD[(Redis)]
    S3[(MinIO / S3)]
    OT[OpenTelemetry Collector<br/>→ Tempo, Prometheus, Loki, Grafana]
  end

  WEB --> GW
  GW --> ID & PR & MA & TA & AP & NO & AG & IN
  AG --> LG
  PR -->|PDF import| LG
  AG -->|tools| PR & MA & TA & AP
  MA --> LG
  MA --> RK
  TA --> LG
  IN -- posting.ingested --> K
  PR -- profile.changed --> K
  K --> MA
  MA -- match.scored --> K
  K --> TA & NO & AP
  TA -- cv.tailored --> K
  AP -- application.* --> K
  K --> NO & RK
  ID & PR & IN & MA & TA & AP & NO & AG & LG --> PG
  GW --> RD
  LG --> RD
  TA --> S3
```

The arrows are the rule of thumb for coupling: **queries are synchronous (HTTP), facts are
asynchronous (Kafka).** A service asks another service a question over HTTP only when it needs the
answer to reply to its own caller. Everything that "happened" (a posting was ingested, a match was
scored, an application was approved) is an event that any service can react to without the
publisher knowing about it.

## Service catalog

| Service | Owns | Scales with | Port |
| --- | --- | --- | --- |
| `gateway` | Routing, JWT check, rate limits, CORS | Requests | 8080 |
| `identity-service` | Users, invites, credentials, refresh tokens, signing keys | Logins | 8081 |
| `profile-service` | Preferences, CV bullets, base CVs, watchlist | Profile edits | 8082 |
| `ingestion-service` | Sources, companies, the posting catalog, source runs | Number of sources | 8083 |
| `matching-service` | Posting and bullet embeddings, matches, bands, feedback | New postings × users | 8084 |
| `tailoring-service` | CV versions, PDFs, ATS reports | Strong matches | 8085 |
| `application-service` | Applications, approvals, follow-ups, daily caps | Applications | 8086 |
| `notification-service` | Channels, notifications, digests, live updates (SSE) | Events | 8087 |
| `llm-gateway` | Provider registry, routing, budgets, usage ledger, response cache | LLM calls | 8088 |
| `agent-service` | Conversations, tool calls, agent runs, prompt versions | Chat sessions | 8089 |
| `ranker-service` | Learned ranking model, training runs | Feedback events | 8090 |

Detail per service is in [03-services.md](03-services.md).

## Technology stack

| Layer | Choice | Why (ADR) |
| --- | --- | --- |
| Language | Java 21 (LTS), Python 3.12 for the ranker | [ADR 0014](adr/0014-java-21-baseline.md), [ADR 0011](adr/0011-python-ranker-service.md) |
| Framework | Spring Boot 4.2, Spring Cloud 2026.0, Spring Modulith 2.2 (outbox and event externalization) | [ADR 0003](adr/0003-kafka-with-modulith-outbox.md) |
| Edge | Spring Cloud Gateway (WebFlux) with Redis rate limiting | [ADR 0006](adr/0006-gateway-and-no-service-registry.md) |
| Auth | Own identity service issuing RS256 JWTs, JWKS, rotating refresh tokens | [ADR 0005](adr/0005-own-identity-service-with-jwt.md) |
| Messaging | Apache Kafka (KRaft), JSON events, transactional outbox | [ADR 0002](adr/0002-kafka-as-event-backbone.md), [ADR 0003](adr/0003-kafka-with-modulith-outbox.md) |
| Data | PostgreSQL 17 + pgvector, database per service, Flyway; JPA or `JdbcClient` per service | [ADR 0004](adr/0004-database-per-service.md), [ADR 0015](adr/0015-jpa-or-jdbc-per-service.md) |
| Cache | Redis | [ADR 0006](adr/0006-gateway-and-no-service-registry.md) |
| Files | S3 API (MinIO locally) | |
| AI | Own LLM gateway with native adapters, no provider SDKs | [ADR 0007](adr/0007-own-llm-gateway.md), [ADR 0008](adr/0008-agent-without-framework.md) |
| ML | PyTorch pairwise ranker served by FastAPI | [ADR 0011](adr/0011-python-ranker-service.md) |
| Frontend | React 19, TypeScript, Vite, TanStack Query, React Router, WebGL2 radar | [ADR 0012](adr/0012-react-spa-with-tanstack-query.md) |
| Observability | OpenTelemetry, Prometheus, Grafana, Tempo, Loki | [ADR 0010](adr/0010-opentelemetry-everywhere.md) |
| Delivery | Maven monorepo, Jib images, GitHub Actions, GHCR, Helm, Terraform | [ADR 0009](adr/0009-monorepo.md), [ADR 0013](adr/0013-deployment-targets.md) |

## Repository layout

```
JobRadar/
├── pom.xml                   parent POM: every version is pinned here
├── platform/                 shared Java libraries (kept deliberately small)
│   ├── jobradar-contracts/   event records and topic names (the published language)
│   └── jobradar-starter/     auto-configuration: security, errors, tracing, Kafka JSON
├── services/
│   ├── gateway/
│   ├── identity-service/
│   ├── profile-service/
│   ├── ingestion-service/
│   ├── matching-service/
│   ├── tailoring-service/
│   ├── application-service/
│   ├── notification-service/
│   ├── llm-gateway/
│   ├── agent-service/
│   └── ranker-service/       Python
├── frontend/                 React app
├── deploy/
│   ├── compose/              docker-compose for the full stack and for infra only
│   ├── helm/jobradar/        Kubernetes chart
│   ├── terraform/            free-tier VM and AWS
│   └── observability/        Grafana dashboards, Prometheus, OTel collector config
├── docs/v2/                  this design
└── .github/                  workflows, templates, Dependabot
```

## Quality attributes and how the design meets them

| Attribute | Target | Mechanism |
| --- | --- | --- |
| Freshness | Hot match notified < 5 min after publication | 1-minute scheduler tick, `hot` topic partition priority, matching consumers scale independently |
| Availability of core flows when AI is down | Ingestion, matching (embedding-only), tracking keep working | LLM gateway fallback chain; matching degrades to vector score; circuit breakers |
| Data isolation | No user sees another user's data | `user_id` from the JWT subject only, never from the request body; per-user queries tested |
| Cost | 0 USD/month at rest | Free LLM tiers by default, budget per user and per day in the LLM gateway, single-VM deployment |
| Changeability | A new source or LLM provider is one class plus config | `SourceConnector` and `ChatProvider` SPIs |
| Operability | Any request traceable end to end | W3C trace context across HTTP and Kafka headers |
