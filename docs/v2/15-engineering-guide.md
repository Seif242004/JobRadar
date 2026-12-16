# 15 · Engineering guide

How code is written in this repository. Every service follows the same shape so
that moving between them costs nothing, and so that a reviewer (or an interviewer)
can predict where a piece of logic lives.

## Repository layout

```
platform/jobradar-contracts   events, topics, envelope, UUIDv7 — no Spring
platform/jobradar-starter     auto-configuration every service gets for free
services/<name>               one Spring Boot application per bounded context
services/ranker-service       Python learned ranker (FastAPI + PyTorch)
frontend/                     React SPA
deploy/                       docker compose, Helm, Terraform, observability
legacy/v1                     the v1 modular monolith, kept for reference while porting
```

The root `pom.xml` is the parent of every Java module and pins every version.
Services never declare a version for a managed dependency.

## Inside a service

```
com.jobradar.<svc>
├── api            controllers, request/response records, mappers  (HTTP edge)
├── application    use-case services, transactions, ports            (orchestration)
├── domain         entities/records, value objects, pure rules       (no Spring, no I/O)
├── infra          JDBC/JPA repositories, Kafka listeners, HTTP clients, adapters
└── config         @Configuration and @ConfigurationProperties
```

Dependency direction is `api → application → domain` and `infra → application/domain`.
`domain` imports nothing from Spring, Jakarta persistence annotations excepted where a
service uses JPA. Each service has an ArchUnit test (`ArchitectureTests`) that enforces this.

## Persistence

* Postgres, one database per service (`jobradar_<svc>`), migrations with Flyway in
  `src/main/resources/db/migration`, named `V1__init.sql`, `V2__<what>.sql`. Never edit an
  applied migration.
* Identity, profile, application, notification and agent use JPA (rich aggregates with
  lifecycle). Ingestion, matching, tailoring and llm-gateway use `JdbcClient` (bulk writes,
  vectors, hand-tuned SQL). See [ADR 0015](adr/0015-jpa-or-jdbc-per-service.md).
* Primary keys are UUIDv7 generated in Java (`UuidV7.next()`), so IDs sort by creation time
  and can be produced before the insert.
* Timestamps are `timestamptz`, mapped to `Instant`. All business time comes from an
  injected `java.time.Clock` so tests can pin it.
* Every service that consumes Kafka has a `processed_event(event_id uuid primary key,
  processed_at timestamptz not null default now())` table for idempotency.
* Modulith creates its own `event_publication` table.

## Events

* Publishing: inside a `@Transactional` use case, call
  `ApplicationEventPublisher.publishEvent(new SomethingHappened(...))` with a record from
  `jobradar-contracts`. Spring Modulith stores it in the outbox in the same transaction and
  the starter externalizes it to Kafka wrapped in an `EventEnvelope`, keyed by the event's
  `key()`, on the event's `topic()`.
* Consuming: a `@KafkaListener(topics = Topics.X)` receives the raw JSON string, reads it with
  `EventEnvelopeReader`, ignores types it does not handle, and wraps the handler in
  `IdempotentConsumer.runOnce(eventId, () -> ...)` inside a transaction.
* Failures retry with back-off, then go to `<topic>.dlt` (`DefaultErrorHandler` +
  `DeadLetterPublishingRecoverer`).
* Never add a field to an event without bumping nothing; never remove or rename one without
  a new event version. Consumers must tolerate unknown fields (the reader is lenient).

## HTTP APIs

* Public APIs live under `/api/<resource>` and are reached through the gateway.
* Service-to-service endpoints live under `/internal/**` and require a client-credentials
  token with scope `internal` (enforced by the starter). Calls use a `RestClient` built from
  the auto-configured builder, which attaches the user's token or a service token.
* Controllers take `CurrentUser` as a parameter; they never read headers to find the user.
* Errors are RFC 9457 problem details. Throw `ApiException.notFound/conflict/badRequest/...`;
  the starter renders them. Validation uses Jakarta Bean Validation on request records.
* Lists use `CursorPage<T>` (`?cursor=&limit=`), never offset paging.
* Every service exposes OpenAPI at `/v3/api-docs` and Swagger UI at `/swagger-ui.html`.

## Configuration and secrets

* Defaults live in `application.yml` and read environment variables with safe local
  defaults. Secrets have **no** default and are documented in `.env.example`.
* Feature-specific settings are typed `@ConfigurationProperties` records under the
  `jobradar.<svc>` prefix.

## Testing

| Kind | Naming | Runs | Uses |
|---|---|---|---|
| Unit | `*Test` | `mvn test` | plain JUnit 5 + AssertJ, no Spring |
| Slice | `*Tests` | `mvn test` | `@WebMvcTest`, `@JdbcTest`, `@DataJpaTest` with mocks |
| Integration | `*IT` | `mvn verify` | `@SpringBootTest` + Testcontainers Postgres/Kafka |
| Architecture | `ArchitectureTests` | `mvn test` | ArchUnit |

Business rules (bands, scoring, validators, state machines) get exhaustive unit tests.
Every controller gets a slice test covering auth, validation and the happy path.

## Style

* Java 21: records for data, sealed interfaces for closed hierarchies, pattern matching,
  virtual threads (enabled by the starter). No Lombok.
* Constructor injection only. No field injection.
* Log with SLF4J, structured key-value where useful, never log tokens, CV text or emails in full.
* Comments explain *why*; names explain *what*.

## Commits

Conventional commits, scoped by module: `feat(matching): ...`, `fix(starter): ...`,
`docs(v2): ...`, `build(ci): ...`. One logical change per commit.
