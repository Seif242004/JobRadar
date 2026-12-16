# ADR 0009: One monorepo for every service

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

Eleven deployables, two shared Java libraries, a Python service, a React app and deployment code.
One developer, with friends possibly contributing. Contracts (events, internal APIs) change together
with their producers and consumers.

## Decision

One Git repository: a Maven reactor whose root `pom.xml` (parent: `spring-boot-starter-parent`
4.2.0) pins or imports every version (Spring Cloud 2026.0.0, Spring Modulith 2.2.0, Testcontainers 2.0.5 through the Boot BOM, Jib) and
lists the modules; `platform/` holds `jobradar-contracts` (events, topics, envelope; no Spring) and
`jobradar-starter` (auto-configuration for security, errors, outbox, clients); `services/`,
`frontend/`, `deploy/`, `docs/v2/` ([02](../02-architecture.md#repository-layout)). CI is
path-filtered so a change builds only what it affects ([11](../11-ci-cd.md#path-filtering)).
Services are still versioned and deployed independently as images.

## Consequences

- An event or API change and all its consumers land in one PR; contract tests run on both sides.
- One place for build rules, versions and quality gates; no dependency drift between services.
- Shared libraries are a coupling risk. Rule: `platform/` holds only contracts and cross-cutting
  plumbing, never domain logic; a change there rebuilds everything, which keeps it rare.
- The repository grows; path filters and Maven `-pl ... -am` keep CI time per PR low.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Repository per service (polyrepo) | Versioned shared libraries, cross-repo PRs and N CI setups for one developer. |
| Gradle multi-project | Equally capable; Maven matches v1 and the Spring Boot parent POM gives managed versions with less build code. |
| Separate repos for frontend and backend only | Splits the contracts the frontend depends on (OpenAPI) from their source. |
