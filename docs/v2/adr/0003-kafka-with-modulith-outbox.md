# ADR 0003: Kafka publishing through the Spring Modulith outbox

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

A service that writes to its database and then sends to Kafka has a dual-write problem: the commit
can succeed and the send fail (lost event), or the send succeed and the commit roll back (phantom
event). Every flow in [07](../07-flows.md) depends on events matching state.

## Decision

Use Spring Modulith 2.2's event publication registry as a transactional outbox, and its event
externalization to Kafka:

1. A use case calls `ApplicationEventPublisher.publishEvent(record)` inside `@Transactional`.
2. Modulith stores the publication in the `event_publication` table in the same transaction.
3. After commit, the starter's `OutboxAutoConfiguration` selects every `DomainEvent`, wraps it in an
   `EventEnvelope`, and routes it to `event.topic()` with `event.key()`.
4. A publication that fails to send stays incomplete and is resubmitted: on restart
   (`spring.modulith.events.republish-outstanding-events-on-restart`) and by a scheduled job that uses
   Modulith's `IncompleteEventPublications` for publications older than a threshold. Completed
   publications are deleted after a retention period.

Consumers are idempotent (`processed_event` table or natural upsert keys), so a resubmission that
duplicates a send is harmless.

## Consequences

- No lost or phantom events; no hand-written outbox table or relay.
- The same publishing code as v1's in-process events, which made porting modules cheap
  ([ADR 0001](0001-microservices-over-modular-monolith.md)).
- Delivery is at-least-once and slightly delayed (after commit); consumers must tolerate both.
- Ordering across resubmissions is not guaranteed; events carry `occurredAt` and consumers that care
  (application status) check state transitions rather than trust arrival order.
- Trace context must be carried across the after-commit hand-off explicitly
  ([12](../12-observability-and-security.md#traces-across-http-and-kafka)).
- Services that only consume (notification, agent) do not need the outbox dependency.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Send to Kafka inside the transaction | Dual write; Kafka transactions do not span the database. |
| Debezium CDC on an outbox table | Robust and log-based, but Kafka Connect and Debezium are heavy for a free VM and add operational work. A good upgrade path if throughput grows. |
| Hand-written outbox + poller | Reinvents what Modulith already provides and tests. |
| Event sourcing | Changes the whole persistence model; not needed for these aggregates. |
