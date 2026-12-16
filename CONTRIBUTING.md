# Contributing to JobRadar

Thanks for taking the time. JobRadar is a portfolio-grade project, so the bar is the one a
production team would set: small focused changes, tests with every behaviour change, and a design
note when a decision is not obvious.

## Development setup

| Tool | Version | Used for |
| --- | --- | --- |
| JDK | 21 (Temurin recommended) | every Java service; use the bundled `./mvnw` |
| Docker + Compose v2 | Docker 25+ | local infrastructure, Testcontainers, images |
| Node.js | 22 LTS | `frontend/` |
| Python | 3.12 | `services/ranker-service/` |
| `make`, `openssl`, `jq` | any | the Makefile and scripts |

```bash
make env          # creates .env from .env.example with generated local secrets (never committed)
make up-infra     # Postgres + pgvector, Kafka, Redis, S3, Mailpit
./mvnw -pl services/profile-service -am spring-boot:run   # run one service from the shell or the IDE
make up           # or the whole stack in containers, with the mock LLM provider (no API keys)
```

The frontend runs without any backend: `cd frontend && npm ci && npm run dev:mock`.

How code is laid out (packages, persistence, events, errors, tests, naming) is described in the
[engineering guide](docs/v2/15-engineering-guide.md). Read it before your first change to a service;
the ArchUnit tests enforce most of it. A change that affects a design decision needs a new or
updated [ADR](docs/v2/adr/README.md).

## Before you push

```bash
make fmt      # Prettier (frontend), ruff (ranker), terraform fmt
make lint     # ESLint with zero warnings, tsc, ruff + mypy, helm lint, terraform fmt, compose config
make test     # unit, slice and ArchUnit tests (Java), Vitest, pytest
make test-it  # Testcontainers integration tests (needs Docker)
```

## Commit style

[Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/), with the service or area as
scope. The release notes are generated from them.

```
feat(matching): add posting freshness to the score blend
fix(ingestion): stop re-ingesting postings whose URL only differs by tracking parameters
docs(adr): record why the ranker is a separate Python service
build(deploy): pin the Kafka image to 4.1
```

Types: `feat`, `fix`, `perf`, `refactor`, `test`, `docs`, `build`, `ci`, `chore`. Use the imperative
mood, keep the subject under 72 characters, and explain *why* in the body when it is not obvious. A
breaking API or event change says `BREAKING CHANGE:` in the footer.

## Pull requests

PRs are squash-merged, so the PR title becomes the commit subject and must follow the style above.
The [PR template](.github/pull_request_template.md) holds the checklist:

- [ ] One concern per PR; unrelated clean-ups go in their own PR.
- [ ] Tests cover the change (unit for rules, slice for HTTP, `*IT` for persistence and Kafka).
- [ ] `make fmt lint test` passes locally; CI (`ci-ok`) is green.
- [ ] No secret, API key, token or personal data in code, tests, fixtures or logs.
- [ ] Database changes are a new Flyway migration; existing migrations are never edited.
- [ ] Event changes are additive, or bump the event version with a migration path.
- [ ] Docs, `.env.example` and the Helm values are updated when configuration changes.

## Reporting bugs and proposing features

Use the issue forms ([bug report](.github/ISSUE_TEMPLATE/bug_report.yml),
[feature request](.github/ISSUE_TEMPLATE/feature_request.yml)). Security problems go through
[SECURITY.md](SECURITY.md), never a public issue.

Everyone taking part follows the [Code of Conduct](CODE_OF_CONDUCT.md).
