# JobRadar

[![CI](https://github.com/Seif242004/JobRadar/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Seif242004/JobRadar/actions/workflows/ci.yml)
[![Live site](https://img.shields.io/badge/live-seif242004.github.io%2FJobRadar-e11d3a)](https://seif242004.github.io/JobRadar/)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F)
![React 19](https://img.shields.io/badge/React-19-61DAFB)

**An Egypt-first job-search copilot for students and early-career engineers.** JobRadar reads job
boards and company careers pages around the clock, ranks every new posting against *your own* CV,
tells you what to apply to **now**, prepares a one-page CV for it from what you already wrote, and
answers questions through an AI agent: *"which of today's postings fit my backend skills?"*,
*"why is this one a 62?"*. Nothing ever leaves in your name without your explicit approval.

**Try it:** the [live demo](https://seif242004.github.io/JobRadar/demo/) runs the whole app in your
browser with sample jobs and CVs, no account needed. The [real site](https://seif242004.github.io/JobRadar/)
is invite-only for now.

[![JobRadar landing page](docs/images/landing.png)](https://seif242004.github.io/JobRadar/)

Under the hood it is ten Spring Boot microservices, a Python learning-to-rank service, a React app
and a multi-provider LLM gateway. Every design decision is written down in
[`docs/v2`](docs/v2/README.md), with an [ADR](docs/v2/adr/README.md) for each trade-off. It replaced a
v1 modular monolith, kept in [`legacy/`](legacy/README.md).

## What it does

- **Freshness first.** About 60 sources are read every hour online (on a one-minute tick in the full
  deploy). A new strong match reaches you as a push on your phone (iPhone Home Screen app included),
  Telegram, ntfy, e-mail or the live radar.
- **Polite, legal sources.** Official ATS boards (Greenhouse, Lever, Workable, Ashby, SmartRecruiters,
  Recruitee, Breezy), Wuzzuf and Bayt public pages within `robots.txt`, remote boards (Remotive,
  Himalayas, Jobicy, Remote OK, Arbeitnow), Google for Jobs through the JSearch API, and any link you
  share. No sign-in to any job board, no browser impersonation, and a source pauses itself when a site
  pushes back. Details: [18 · Where jobs come from](docs/v2/18-job-sources.md).
- **Fake-job filtering you can read.** Every posting gets a trust score with named flags
  (`PAY_TO_APPLY`, `MLM`, `CONTACT_ONLY_WHATSAPP_OR_TELEGRAM`, `UNREALISTIC_PAY`, ...); low-trust
  postings are held back *and the reason is shown*.
- **Explainable ranking that learns.** Hard eligibility filters (Egypt or remote-from-Egypt, level,
  age), then a blend of pgvector similarity, an LLM rerank and a PyTorch pairwise ranker trained on
  what *you* apply to and skip. Every score comes with a one-line reason.
- **Several job tracks at once.** "Backend", "AI engineer" and "Full-stack" each keep their own roles,
  keywords and base CV, and every match records the track it fits best.
- **CVs that never invent.** Tailoring only selects and orders bullets you wrote; a deterministic
  validator rejects any new skill, number or employer. Suggested rewrites arrive as diffs flagged
  `NEW_SKILL` / `NEW_NUMBER` / `NEW_ENTITY`, accepted one by one.
- **Three ways to build your profile:** upload a PDF (parsed into draft bullets; the file is never
  stored), talk to the copilot's CV-builder mode for ten minutes, or type it in.
- **Review-first applying, made fast.** A one-tap review queue with bulk approve, sending from your
  own Gmail with duplicate-send protection and a daily cap. No auto-apply, ever.
- **Outcomes, measured.** The share of sent applications that reach an interview within N days, by
  source, track and CV version, computed from your own history and shown with its denominator.
- **Any LLM, no lock-in.** An own LLM gateway with native adapters for 15+ providers (NVIDIA, Groq,
  Gemini, OpenRouter, OpenAI, Anthropic, Mistral, Ollama, vLLM, ...), per-route fallback chains,
  circuit breakers, per-user and global daily budgets, and a deterministic mock provider, so the
  whole system runs offline with zero API keys.

## Architecture

```mermaid
flowchart LR
  user([Browser]) --> WEB[web<br/>React 19 SPA]
  WEB -->|/api| GW[gateway<br/>Spring Cloud Gateway]
  GW --> ID[identity] & PR[profile] & IN[ingestion] & MA[matching] & TA[tailoring] & AP[application] & NO[notification] & AG[agent]
  AG --> LG[llm-gateway]
  PR & MA & TA --> LG
  MA --> RK[ranker<br/>Python, PyTorch]
  LG --> LLM[(15+ LLM providers<br/>or MockProvider)]
  IN -- posting.ingested --> K[(Kafka)]
  PR -- profile.changed --> K
  K --> MA -- match.scored --> K
  K --> TA -- cv.tailored --> K
  K --> AP -- application.* --> K
  K --> NO & RK
  ID & PR & IN & MA & TA & AP & NO & LG & AG --> PG[(PostgreSQL 17 + pgvector<br/>one database per service)]
  GW & LG --> RD[(Redis)]
  TA & RK --> S3[(S3)]
```

**Queries are synchronous (HTTP), facts are asynchronous (Kafka).** Each service owns its database;
events leave through a transactional outbox (Spring Modulith), so a state change and its event can
never disagree; consumers are idempotent; one trace follows a posting from connector to push across
HTTP and Kafka hops. Details: [architecture](docs/v2/02-architecture.md),
[services](docs/v2/03-services.md), [events](docs/v2/05-events.md), [flows](docs/v2/07-flows.md).

## How it runs online, for free

The full system wants Kafka, Redis and one container per service. The live site runs the same code
on four free services instead ([21 · Free split deploy](docs/v2/21-free-split-deploy.md)):

| Part | Where | What it does |
| --- | --- | --- |
| Website | GitHub Pages | The React app, deployed on every merge to `main` |
| API | Render free web service | All ten services in one Java process ([`services/lite`](services/lite/README.md)): Kafka is swapped for an in-process event bus behind the same outbox |
| Database | Supabase free Postgres | One schema per service, pgvector for embeddings |
| Job refresh | GitHub Actions, hourly | The same process in refresh mode: reads every due source, lets matching and alerts catch up, exits |

## Tech stack

| Layer | Choice |
| --- | --- |
| Services | Java 21, Spring Boot 4.2, Spring Cloud Gateway (2026.0), Spring Modulith 2.2 outbox, Flyway |
| Messaging | Apache Kafka 4 (KRaft), JSON events from a shared contracts module, dead-letter topics |
| Data | PostgreSQL 17 + pgvector (database per service), Redis 7, S3 API |
| Auth | Own identity service: RS256 JWTs, JWKS with key rotation, rotating refresh tokens, client-credentials service tokens |
| AI | Own LLM gateway (native HTTP adapters, routing, budgets, cache), tool-using agent without a framework, PyTorch pairwise ranker on FastAPI |
| Frontend | React 19, TypeScript, Vite, TanStack Query, React Router, SVG radar, MSW mock mode |
| Observability | OpenTelemetry, Prometheus, Grafana, Tempo, Loki, structured ECS logs |
| Delivery | Maven monorepo, Jib (multi-arch images), Docker Compose, Helm, Terraform (Oracle Always Free VM; AWS reference), GitHub Actions, GHCR, Trivy, CodeQL, Dependabot |
| Testing | JUnit 5, Spring slice tests, ArchUnit, Testcontainers, WireMock, Vitest + Testing Library + MSW, pytest |

## Run it in 5 minutes

You need Docker with Compose v2, JDK 21 (to build the images), `openssl`, `jq` and about 10 GB of
free memory. **No API key is needed:** the LLM gateway answers from its mock provider until you add
one to `.env`.

```bash
git clone https://github.com/Seif242004/JobRadar.git && cd JobRadar
make up          # creates .env with generated local secrets, builds the images, starts everything
make demo-seed   # logs in as the admin, imports an example profile, ingests a public job board
```

Open **http://localhost:3000** and log in with `JOBRADAR_ADMIN_EMAIL` / `JOBRADAR_ADMIN_PASSWORD`
from `.env`. Every e-mail the system sends lands in Mailpit at http://localhost:8025. `make up-obs`
adds Grafana at http://localhost:3001 with three dashboards: service RED metrics, Kafka consumers and
the outbox, and LLM tokens, cost and fallbacks.

**Only the UI, no backend at all:**

```bash
cd frontend && npm ci && npm run dev:mock     # http://localhost:5173, any e-mail and a 10-character password
```

More: `make up-infra` (Postgres, Kafka, Redis, S3 and Mailpit only, to run a service from the IDE),
`make test`, `make test-it`, `make lint`, `make logs s=matching-service`, `make down`, `make clean`;
`make help` lists them all. Ports, Docker Hub rate limits and the free-VM edge are described in
[deploy/compose](deploy/compose/README.md).

## Demo walkthrough

1. **Radar.** After `make demo-seed`, postings from the public board stream in; fresh, well-fitting
   ones glow near the centre. Open one to see its score blend and one-line reason.
2. **Ask why.** Ask the copilot *"why is this posting a 62?"* or *"which of today's postings fit my
   backend track?"*. It answers from your own data through read-only and propose-only tools.
3. **CV studio.** Generate a tailored one-page CV for a strong match and read its ATS report; accept a
   suggested rewrite and see the validator flag anything it invented.
4. **Review queue.** Approve a proposed application in one tap and find the e-mail in Mailpit.
5. **Feedback loop.** Skip some postings and apply to others; the ranker retrains on that feedback.
6. **Under the hood.** With `make up-obs`, follow one posting's trace across ingestion, Kafka,
   matching and notification in Grafana, and watch the LLM dashboard as the mock provider answers.

## Repository layout

```
JobRadar/
├── pom.xml                  parent POM: versions, plugins (Jib), quality gates
├── platform/
│   ├── jobradar-contracts/  event records and topic names: the published language
│   └── jobradar-starter/    security, errors, tracing, Kafka JSON, outbox defaults
├── services/                gateway, identity, profile, ingestion, matching, tailoring, application,
│                            notification, llm-gateway, agent (Java), ranker-service (Python), and
│                            lite: all of them in one process for the free deploy
├── frontend/                React app (GitHub Pages, or its nginx image)
├── deploy/
│   ├── free/                SQL run by the hourly refresh: status report, housekeeping, keep-awake
│   ├── compose/             infrastructure, full stack, observability; Caddy for a VM
│   ├── oracle/              scripts for the Oracle Always Free VM
│   ├── observability/       OTel Collector, Prometheus rules, Tempo, Loki, Grafana dashboards
│   ├── helm/jobradar/       Kubernetes chart
│   ├── terraform/           Oracle Always Free VM and AWS (reference, costs money)
│   └── scripts/             init-env.sh, demo-seed.sh
├── docs/
│   ├── v2/                  the design: 21 documents and 15 ADRs
│   └── images/              pictures used in this README
├── legacy/v1/               the v1 modular monolith, kept for reference
└── .github/                 CI, images, CodeQL, releases, hourly refresh, source check, templates
```

## Documentation

Start at [docs/v2/README.md](docs/v2/README.md). The short tour:
[vision](docs/v2/01-vision-and-scope.md) → [architecture](docs/v2/02-architecture.md) →
[ADR 0001: why microservices](docs/v2/adr/0001-microservices-over-modular-monolith.md) →
[flows](docs/v2/07-flows.md) → [AI agent and LLM gateway](docs/v2/08-ai-agent.md) →
[benchmark against the closest product](docs/v2/17-raya-benchmark.md). Operations:
[deployment](docs/v2/10-deployment.md), [CI/CD](docs/v2/11-ci-cd.md),
[observability and security](docs/v2/12-observability-and-security.md),
[testing strategy](docs/v2/13-testing-strategy.md), the
[free split deploy](docs/v2/21-free-split-deploy.md) that runs the live site, and the
[engineering guide](docs/v2/15-engineering-guide.md) for how code is laid out. Each service folder
also has a short README.

## Testing

| Level | What | Runs |
| --- | --- | --- |
| Unit (`*Test`) | business rules in each service's `domain` and `application` packages | `make test`, every PR |
| Slice (`*Tests`) | a `@WebMvcTest` per controller with the real security chain; ArchUnit layering rules | `make test`, every PR |
| Integration (`*IT`) | Testcontainers with PostgreSQL + pgvector and Kafka: migrations, outbox to Kafka, idempotent consumers | `make test-it`, every PR |
| Frontend | Vitest + Testing Library + MSW page tests; ESLint with zero warnings; `tsc` | every PR |
| Ranker | pytest (features, loss, a training smoke test that must beat random order), ruff, mypy `--strict` | every PR |
| Deployment | `helm lint` + kubeconform, `terraform validate`, `docker compose config`, actionlint | PRs touching them |

CI builds only what changed (a path filter per service), publishes JUnit and JaCoCo summaries, and
reports one required check, `ci-ok`. Images are built with Jib for amd64 and arm64, pushed to GHCR
and scanned by Trivy; CodeQL covers Java, TypeScript and Python. Strategy:
[docs/v2/13](docs/v2/13-testing-strategy.md).

## Roadmap

| Milestone | Scope |
| --- | --- |
| v2.0 Walking skeleton | build root, identity, gateway, profile, ingestion, matching, minimal llm-gateway, notification, radar UI, compose, CI |
| v2.1 Tailor and apply | tailoring with the no-invention validator, review queue and Gmail sending, trust scoring |
| v2.2 LLM gateway and copilot | native adapters, routing, fallback, budgets; LLM rerank; the tool-using agent |
| v2.3 Onboarding and CV studio | onboarding wizard, PDF import, conversational CV builder, suggestion diffs, job tracks |
| v2.4 Learned ranker | PyTorch pairwise ranker trained on feedback, promoted only when it improves |
| v2.5 Production hardening | SLO burn-rate alerts, Helm on kind in CI, encrypted backups with tested restore |

Definitions of done: [docs/v2/14-roadmap.md](docs/v2/14-roadmap.md).

## Contributing and security

[CONTRIBUTING.md](CONTRIBUTING.md) covers the development setup, commit style and PR checklist;
[SECURITY.md](SECURITY.md) explains how to report a vulnerability privately. Everyone taking part
follows the [Code of Conduct](CODE_OF_CONDUCT.md).

## Licence

[MIT](LICENSE).
