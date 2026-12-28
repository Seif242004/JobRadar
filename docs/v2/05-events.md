# 05. Events

## Principles

1. **Events are facts in the past tense** (`posting.ingested`, not `ingest-posting`).
2. **The publisher owns the schema.** Records live in `platform/jobradar-contracts`; consumers depend
   on that artifact, never on the publisher's internals.
3. **At-least-once delivery, idempotent consumers.** Every event has a unique `eventId`; every consumer
   records processed IDs (or uses a natural upsert key) so a redelivery is harmless.
4. **Transactional outbox.** A service writes its state change and the event in the same database
   transaction (Spring Modulith event publication registry), and the event is externalized to Kafka
   after commit. No dual-write. Incomplete publications are retried on restart
   ([ADR 0003](adr/0003-kafka-with-modulith-outbox.md)).
5. **Thin events, fat queries.** Events carry IDs and the few fields consumers route on; consumers
   fetch details over HTTP when they need them. This keeps schemas stable and personal data out of the
   log.
6. **Ordering where it matters.** The partition key is the aggregate whose order matters: posting ID
   for posting events, user ID for user-scoped events.

## Envelope

Every message is JSON with this envelope (record `EventEnvelope<T>`):

```json
{
  "eventId": "0193b1d6-7d40-7c1e-9a3e-2f4d6c1a9b10",
  "type": "posting.ingested",
  "version": 1,
  "occurredAt": "2026-12-16T00:01:12Z",
  "source": "ingestion-service",
  "subject": "5f6c...",
  "data": { "...": "type-specific payload" }
}
```

`subject` is the event's partition key: the posting ID for posting events, the user ID otherwise.
`data` is the event record itself; `version` and `type` come from it. Producers render the envelope
through the outbox (Spring Modulith externalization, `EventEnvelope.of`); Java consumers read it with
the starter's `EventEnvelopeReader`, the ranker with Pydantic. `feedback.recorded` is pinned by a
contract fixture (`matching-service/src/test/resources/contracts/feedback-recorded.json`) that
matching's tests render and the ranker's tests parse.

Kafka headers carry `traceparent` (W3C trace context) so a trace spans HTTP and Kafka hops.

## Topics

| Topic | Key | Partitions | Retention | Producer | Consumers |
| --- | --- | --- | --- | --- | --- |
| `jobradar.user.v1` | userId | 3 | compacted + 30 d | identity | profile, matching, tailoring, application, notification, agent, llm-gateway |
| `jobradar.profile.v1` | userId | 3 | 7 d | profile | matching |
| `jobradar.posting.v1` | postingId | 6 | 14 d | ingestion | matching |
| `jobradar.match.v1` | userId | 6 | 7 d | matching | tailoring, notification |
| `jobradar.feedback.v1` | userId | 3 | 90 d | matching | ranker |
| `jobradar.cv.v1` | userId | 3 | 7 d | tailoring | application, notification |
| `jobradar.application.v1` | userId | 3 | 30 d | application | notification |
| `*.dlt` | same | same | 14 d | Spring Kafka error handler | ops |

One topic per aggregate (not per event type) keeps per-aggregate ordering; consumers filter on
`type`. The consumers column lists who subscribes today; the agent reads matches over HTTP when the
user asks, and matching does not subscribe to `jobradar.application.v1` (an application reaches it
only as the user's own feedback, `POST /matches/{postingId}/feedback` with kind `APPLIED`). Failed records go to `<topic>.dlt` after three retries with exponential backoff.

## Catalog (version 1)

| Type | Payload |
| --- | --- |
| `user.registered` | `userId, email, displayName` |
| `user.deleted` | `userId` |
| `profile.changed` | `userId, changed: [PREFERENCES \| BULLETS \| BASE_CVS \| HEADER]` (track changes report `PREFERENCES`) |
| `posting.ingested` | `postingId, source, companyName, title, location, remotePolicy, postedAt?, firstSeenAt, freshness: HOT\|BACKLOG` |
| `posting.updated` | `postingId, fields[]` |
| `posting.closed` | `postingId, reason` |
| `match.scored` | `userId, postingId, eligible, fitScore?, rankerScore?, band, priority, reason?, ageMinutes` |
| `match.saved-closing` | `userId, postingId, deadline` |
| `feedback.recorded` | `userId, postingId, kind: APPLIED\|SKIPPED\|SAVED\|HIDDEN, fitScore?` |
| `cv.tailored` | `userId, postingId, cvVersionId, atsScore, pdfKey` |
| `application.proposed` | `userId, applicationId, postingId, channel` |
| `application.approved` | `userId, applicationId, postingId` |
| `application.sent` | `userId, applicationId, postingId, sentAt` |
| `application.status-changed` | `userId, applicationId, postingId, from, to` |
| `application.interview-soon` | `userId, applicationId, postingId, interviewAt` |

## Schema evolution

- Adding an optional field is compatible; consumers ignore unknown fields (`FAIL_ON_UNKNOWN_PROPERTIES=false`).
- Removing or renaming a field, or changing its meaning, is a new `version`; the producer publishes
  both versions until every consumer has moved, then stops the old one.
- `docs/v2/asyncapi.yaml` (planned for v2.5, see [14](14-roadmap.md#v25-production-hardening)) will
  document every channel and message; CI will then check that each record in `jobradar-contracts` has
  a matching AsyncAPI message. Until then the records and this catalog are the reference.

## Why not Avro and a schema registry?

JSON with Java records and an AsyncAPI document is readable in Kafka UI, needs no extra
infrastructure on a free-tier VM, and the contracts artifact gives compile-time safety for the Java
consumers. The ranker (Python) consumes one topic and validates with Pydantic. A schema registry is the
first thing to add if the number of teams grows ([ADR 0002](adr/0002-kafka-as-event-backbone.md)).
