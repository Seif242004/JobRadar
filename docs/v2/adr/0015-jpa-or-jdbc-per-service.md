# ADR 0015: JPA or JdbcClient, chosen per service

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

With a database per service ([ADR 0004](0004-database-per-service.md)), each service can choose
its persistence style. The services differ: some manage aggregates with lifecycles and invariants,
others do bulk inserts, vector queries and hand-tuned SQL where an ORM gets in the way.

## Decision

| Style | Services | Why |
| --- | --- | --- |
| **Spring Data JPA** (Hibernate) | identity, profile, application, notification, agent | Rich aggregates with lifecycles (user and refresh-token families, profile with tracks, drafts and suggestions, the application state machine, conversations); dirty checking and optimistic locking (`@Version`) fit |
| **`JdbcClient`** (Spring JDBC) | ingestion, matching, tailoring, llm-gateway | Bulk upserts (`ON CONFLICT`), pgvector operators and HNSW queries, append-heavy ledgers, SQL that should be read and tuned as SQL |

Rules for both: Flyway owns the schema (`ddl-auto=validate` for JPA, never `update`); UUIDv7 IDs
generated in Java; `Instant` for `timestamptz`; no lazy loading across transaction boundaries
(`spring.jpa.open-in-view=false`); repositories live in `infra` and are reached through ports from
`application` ([15](../15-engineering-guide.md#persistence)).

## Consequences

- Each service uses the tool that fits its access pattern; the reasoning is easy to defend in review.
- Two styles to know; the shared conventions keep services predictable.
- JPA services must watch for N+1 queries (tests assert query counts on hot paths); JDBC services
  write more mapping code, kept in small row mappers.
- `domain` packages of JPA services carry `jakarta.persistence` annotations, the one exception to "no
  framework in domain", allowed by the ArchUnit rules.

## Alternatives considered

| Option | Why not |
| --- | --- |
| JPA everywhere | Poor fit for pgvector, bulk upserts and ledgers; native queries everywhere defeat the purpose. |
| `JdbcClient` everywhere | Reimplements aggregate tracking and optimistic locking for the lifecycle-heavy services. |
| jOOQ | Excellent typed SQL with PostgreSQL support in the open-source edition, but it adds code generation to the build; `JdbcClient` is enough for four services' SQL. |
| Spring Data JDBC | A middle ground; considered for profile, but JPA's maturity for nested aggregates won. |
