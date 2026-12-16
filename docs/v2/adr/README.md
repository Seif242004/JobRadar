# Architecture Decision Records

Each record states one decision, the context that forced it, its consequences (including the costs)
and the options that lost. Format: MADR-lite (Status, Context, Decision, Consequences, Alternatives
considered). A decision is changed by a new ADR that supersedes the old one; accepted ADRs are not
edited except to mark them superseded.

| # | Decision | Status |
| --- | --- | --- |
| [0001](0001-microservices-over-modular-monolith.md) | Microservices over the v1 modular monolith | Accepted |
| [0002](0002-kafka-as-event-backbone.md) | Kafka as the event backbone | Accepted |
| [0003](0003-kafka-with-modulith-outbox.md) | Kafka publishing through the Spring Modulith outbox | Accepted |
| [0004](0004-database-per-service.md) | Database per service | Accepted |
| [0005](0005-own-identity-service-with-jwt.md) | Own identity service issuing JWTs | Accepted |
| [0006](0006-gateway-and-no-service-registry.md) | Spring Cloud Gateway, and no service registry | Accepted |
| [0007](0007-own-llm-gateway.md) | Own LLM gateway with native adapters | Accepted |
| [0008](0008-agent-without-framework.md) | An agent loop without a framework | Accepted |
| [0009](0009-monorepo.md) | One monorepo for every service | Accepted |
| [0010](0010-opentelemetry-everywhere.md) | OpenTelemetry everywhere | Accepted |
| [0011](0011-python-ranker-service.md) | A Python service for the learned ranker | Accepted |
| [0012](0012-react-spa-with-tanstack-query.md) | React single-page app with TanStack Query | Accepted |
| [0013](0013-deployment-targets.md) | Deployment targets: compose, free VM, Helm, AWS reference | Accepted |
| [0014](0014-java-21-baseline.md) | Java 21 as the baseline | Accepted |
| [0015](0015-jpa-or-jdbc-per-service.md) | JPA or JdbcClient, chosen per service | Accepted |

## Template

```markdown
# ADR NNNN: Title in the imperative or as the chosen option

- **Status:** Proposed | Accepted | Superseded by ADR NNNN
- **Date:** YYYY-MM-DD

## Context
The forces at play: requirements, constraints, what changed.

## Decision
What we do, stated so that code can be checked against it.

## Consequences
Positive and negative, including what it costs and what it rules out.

## Alternatives considered
| Option | Why not |
```
