# ADR 0002: Kafka as the event backbone

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

v1 used SQS queues: point-to-point, one consumer per message, AWS-only. v2 has several consumers per
fact (`match.scored` goes to tailoring, notification and the agent; `user.deleted` to eight
services), needs per-user ordering, replay for a new consumer or a bug fix, and must run on a laptop
and a free VM with no cloud dependency.

## Decision

Apache Kafka in KRaft mode (no ZooKeeper), one topic per aggregate (`jobradar.<aggregate>.v1`)
keyed by the aggregate whose order matters, JSON envelopes defined as Java records in
`jobradar-contracts`, at-least-once delivery with idempotent consumers, dead-letter topics after three
retries ([05](../05-events.md)). Synchronous HTTP is kept for queries; events carry facts.

## Consequences

- Fan-out is free: a new consumer subscribes without the producer changing.
- Replay by resetting a consumer group's offsets, within retention; the user topic is compacted so
  the latest state per user survives.
- Ordering per partition key gives per-user and per-posting order, which is all the domain needs.
- Kafka is the heaviest piece of infrastructure on the free VM (~1.5 GB); a single broker means no
  broker-level redundancy there, which is accepted for a friends-only deployment.
- JSON without a schema registry relies on discipline (records, AsyncAPI, compatibility rules); a
  registry is the first addition if more teams or languages produce events.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Keep SQS (+ SNS for fan-out) | AWS-only, no replay, no local parity without LocalStack, costs outside the free tier at scale. |
| RabbitMQ | Good routing and lighter. Classic queues delete messages on ack (no replay); RabbitMQ Streams add a log, but per-key ordering with competing consumers needs extra work and the ecosystem around it is smaller. |
| Redis Streams | Light and already present, but weaker durability guarantees and tooling; consumer groups and retention are less mature. |
| Postgres `LISTEN/NOTIFY` or polling the outbox from consumers | Couples consumers to the producer's database, breaking [ADR 0004](0004-database-per-service.md). |
| Avro + schema registry | Extra infrastructure and tooling on a free VM for a single-team monorepo; revisit later. |
