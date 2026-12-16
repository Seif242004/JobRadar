# 11. CI/CD

GitHub Actions does everything; for a public repository its runners, GHCR storage for public images,
CodeQL and Dependabot are free. The workflows in `.github/workflows/` today are still v1's (Java 25,
`infra/`, `web/`); this document is the v2 target they are replaced with as the services land
([14](14-roadmap.md)).

## Pipeline at a glance

```mermaid
flowchart LR
  PR[pull request] --> CH[changes<br/>path filter]
  CH --> J[java matrix<br/>unit + slice + IT]
  CH --> FE[frontend<br/>lint, types, test, build]
  CH --> PY[ranker<br/>ruff, mypy, pytest]
  CH --> API[contracts<br/>openapi-diff, asyncapi]
  CH --> HC[helm lint + kind install]
  CH --> TF[terraform fmt/validate]
  J & FE & PY & API & HC & TF --> OK{required checks}
  M[push to main] --> IMG[Jib images → GHCR<br/>sha tag] --> TV[Trivy scan → SARIF]
  T[tag v2.x.y] --> REL[release: versioned images,<br/>Helm chart OCI, notes]
  REL -. manual approval .-> DEP[deploy to VM]
```

## Workflows

| File | Trigger | Jobs |
| --- | --- | --- |
| `ci.yml` | `pull_request`, push to `main` | changes, java, frontend, ranker, contracts, helm, terraform |
| `images.yml` | push to `main`, tags `v*` | build and push images, Trivy |
| `codeql.yml` | push, PR, weekly | CodeQL for Java, TypeScript, Python |
| `release.yml` | tags `v2.*` | release notes, chart package, image promotion |
| `deploy.yml` | `workflow_dispatch`, environment `prod` | SSH deploy of a tag to the free VM |
| `dependabot.yml` | weekly / monthly | Maven, npm, pip, GitHub Actions, Docker base images |

Every workflow sets `permissions: contents: read` at the top and widens per job
(`packages: write` for GHCR, `security-events: write` for SARIF). PR runs use
`concurrency: ci-${{ github.ref }}` with `cancel-in-progress: true`. Third-party actions are pinned to
a commit SHA; Dependabot keeps the pins current.

## Path filtering

The `changes` job (`dorny/paths-filter`) emits which modules changed:

| Changed path | Runs |
| --- | --- |
| `pom.xml`, `platform/**`, `.mvn/**` | every Java module (shared code changed) |
| `services/<name>/**` | that service only (`-pl services/<name> -am`) |
| `frontend/**` | frontend job |
| `services/ranker-service/**` | ranker job |
| `deploy/helm/**` | helm job |
| `deploy/terraform/**` | terraform job |
| `docs/**` only | link check, nothing else |

Skipped jobs report success through a final `ci-ok` job that `needs` all of them, so branch
protection can require one stable check name whatever the filter skipped.

## Java

```yaml
- uses: actions/setup-java@v4
  with: { distribution: temurin, java-version: "21", cache: maven }
- run: ./mvnw -B -ntp -pl ${{ matrix.module }} -am verify
```

- `mvn test` runs unit (`*Test`), slice (`*Tests`) and ArchUnit tests; `verify` adds integration tests
  (`*IT`) with Testcontainers (Postgres + pgvector, Kafka, Redis, MinIO) on the runner's Docker
  ([13](13-testing-strategy.md)). Testcontainers reuse is off in CI so every run starts clean.
- The Maven repository is cached by `setup-java`, keyed on the hash of every `pom.xml`.
- JaCoCo reports are uploaded as artifacts; the gate is 80 % line coverage on `domain` packages,
  where the business rules live, not a global number that rewards testing getters.
- The tailoring job installs the Typst CLI before tests that render real PDFs (as in v1).

## Frontend

`npm ci` → `npm run lint` (ESLint, no warnings allowed) → `npm run typecheck` (`tsc --noEmit`) →
`npm test` (Vitest + Testing Library + MSW) → `npm run build`. On `main`, Playwright runs a short
end-to-end suite against the production build in MSW mock mode. The `dist/` artifact is kept for the
web image.

## Python ranker

`uv sync --frozen` → `ruff check` → `ruff format --check` → `mypy --strict src` → `pytest` (unit tests
for features and the loss, a training smoke test on 200 synthetic pairs that must beat random
ordering, and FastAPI tests with `TestClient`).

## Contracts

- **OpenAPI diff.** Each service's integration test writes its live `/v3/api-docs` to
  `target/openapi.json`; the job compares it with the committed `services/<name>/openapi.json` using
  `openapi-diff`. A breaking change fails unless the PR also bumps the media type version
  ([06](06-api-contracts.md)); a non-breaking change fails until the committed spec is updated, so
  the spec in git is always the truth.
- **Events.** A test in `jobradar-contracts` checks that every `DomainEvent` record is registered in
  `EventTypes`, and, once `docs/v2/asyncapi.yaml` exists, that every record has an AsyncAPI message
  ([05](05-events.md)).
- **Consumer expectations** against the shapes in [16](16-internal-apis.md) run as part of each
  consumer's tests ([13](13-testing-strategy.md)).

## Images and scanning

- `./mvnw -B -ntp -Pfast package jib:build -Djib.to.tags=${GITHUB_SHA::7}` builds every changed
  service for `linux/amd64,linux/arm64` (the free VM is Arm) and pushes to
  `ghcr.io/seif242004/jobradar/<service>`, authenticating with the job's `GITHUB_TOKEN`. No Docker
  daemon is needed. The ranker and web images use `docker/build-push-action` with Buildx.
- Trivy scans each pushed image and the repository's lockfiles; results go to GitHub code scanning
  as SARIF. The job fails on a `CRITICAL` vulnerability that has a fixed version.
- CodeQL (`security-extended` queries) runs on every PR and weekly.
- gitleaks runs on every push; Dependabot security updates are on.

## Releases

1. Conventional commits on `main` (`feat(matching): …`) feed the release notes.
2. A tag `v2.1.0` triggers `release.yml`: it re-tags the already scanned `sha` images as `2.1.0`
   (promotion, not rebuild), packages the Helm chart with `appVersion: 2.1.0` and pushes it to GHCR
   as an OCI artifact, and creates the GitHub release with generated notes.
3. `deploy.yml` is run by hand with the tag; the `prod` environment requires the owner's approval,
   holds the VM's SSH key as an environment secret, and runs `docker compose pull && up -d` one
   service at a time, then a smoke test (`/actuator/health` of each service, a login, one match list).

## Dependabot

One grouped PR per ecosystem (`maven`, `npm`, `pip`, `github-actions`, `docker`, `docker-compose`),
at most one or two open at a time: libraries weekly, CI actions and container images monthly. Only
minor and patch versions come in; majors change APIs and are upgraded by hand, like Spring Boot and
Spring Cloud in [ADR 0014](adr/0014-java-21-baseline.md). The config sets no custom labels, so
Dependabot never comments about missing ones, and there is no CODEOWNERS file, so update PRs do not
ask the owner for a review.

## Branch protection (recommended, not applied)

These are settings the owner can turn on in the repository; this design does not apply them.

- Protect `main`: changes only through pull requests; require the `ci-ok`, `codeql` and `images`
  (on main) checks; require branches to be up to date before merging.
- Linear history (squash merge) so each PR is one conventional commit; block force pushes and
  deletion of `main`.
- Require conversation resolution before merge. A required approving review makes sense once
  there is a second maintainer; for a solo repository the required checks are the gate.
- Restrict who can create `v*` tags, since a tag triggers a release.
- Optional: require signed commits.

## Time budget

A typical PR touching one service finishes in under 8 minutes: path filtering skips the other nine
services, the Maven cache avoids downloads, and Testcontainers start Postgres and Kafka once per
module through Spring Boot's `@ServiceConnection` with shared containers.
