# ADR 0001: Microservices over the v1 modular monolith

- **Status:** Accepted
- **Date:** 2026-12-15
- **Deciders:** Seif (owner)

## Context

v1 was a Spring Modulith modular monolith (Java 25, Spring Boot 4.1) split into three deployables
(`api`, `ingestion-worker`, `tailoring-worker`) on SQS. Its own research note argued for exactly
that shape: "three deployables, not eight microservices", because a student budget cannot run eight
services and the module boundaries already give most of the design benefit. That argument was right
for v1 and it is the first thing an interviewer will raise about v2.

What changed between v1 and v2:

1. **The goals changed.** v1 was a personal tool for one user. v2 is multi-user (invite-only), adds
   an AI agent, a multi-provider LLM gateway and a learned ranker, and doubles as a portfolio piece
   whose purpose includes showing how a distributed system is built, tested, observed and shipped.
   Learning those skills (service contracts, event-driven integration, distributed tracing, per-service
   data ownership, independent deployment) is an explicit goal, not a side effect.
2. **The load profile is uneven.** Ingestion is bursty and I/O bound; matching scales with
   postings × users; LLM work is slow, rate-limited by providers and has to be budgeted; the agent
   holds long SSE connections; identity and profile are light. In one process these compete for the
   same thread pools, memory and restarts.
3. **One part is not Java.** The learned ranker is PyTorch. Embedding it in the JVM (ONNX, DJL) is
   possible, but training and iterating on it is natural only in Python, so at least one separate
   process exists anyway.
4. **The boundaries are already proven.** v1's Modulith modules (profile, ingestion, matching,
   tailoring, apply, notifier, tracker) were verified by `ApplicationModules.verify()` and talked
   through events. The risky part of a split, finding the seams, was done in v1.

## Decision

Build v2 as nine Spring Boot services plus a Spring Cloud Gateway and a Python ranker, one per
bounded context ([02](../02-architecture.md)), each owning its database ([ADR 0004](0004-database-per-service.md))
and integrating through Kafka for facts and HTTP for queries ([ADR 0002](0002-kafka-as-event-backbone.md)).

Spring Modulith stays, in a different role: each service uses its event publication registry as a
transactional outbox and its event externalization to publish to Kafka
([ADR 0003](0003-kafka-with-modulith-outbox.md)). That is the bridge from v1: a v1 module published
an in-process event with `ApplicationEventPublisher`; a v2 service publishes the same kind of record
the same way, and Modulith moves it to Kafka after commit. Porting a module is mostly moving its
package into a service and replacing direct calls with events or HTTP clients.

## Consequences

**Positive**
- Ingestion, matching and llm-gateway scale and fail independently; a provider outage or a slow
  connector does not touch login or the review queue.
- The ranker is a first-class Python service with its own tooling and release cadence.
- Each service is small enough to understand in one sitting, and the repository demonstrates the
  practices the owner wants to learn and show.
- Security boundaries are real: only llm-gateway holds provider keys; only identity holds signing
  keys; a compromised notification service cannot read CVs.

**Negative, and accepted with eyes open**
- Much more operational surface: 11 deployables, Kafka, 9 databases, tracing infrastructure. A single
  free VM can carry it (see the memory budget in [10](../10-deployment.md)), but just barely.
- Distributed-systems failure modes that the monolith did not have: partial failures, eventual
  consistency between services, duplicate delivery, contract drift. Each needs a mechanism (outbox,
  idempotent consumers, DLTs, contract tests, tracing) and the cost of building them.
- Slower feature work across boundaries: a feature touching profile, matching and the UI needs
  coordinated contract changes. The monorepo ([ADR 0009](0009-monorepo.md)) keeps this to one PR.
- Local development needs Docker and more RAM; mock mode and infra-only compose reduce that.
- For a product with a handful of users, this is over-engineered **on purpose**. If learning and
  demonstrating distributed design were not goals, the v1 shape with an added Python ranker would be
  the better choice.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Keep the v1 modular monolith, add features | Cheapest and simplest. Rejected because it does not meet the learning goal, and the uneven load (LLM, ingestion, SSE) and the Python ranker would still force separate processes. |
| Modulith with more deployables (v1 shape, 4–5 processes, shared database) | Shared database couples schemas and hides boundaries that services would force; it gives the operational cost of several processes without the ownership benefits. |
| Fewer, coarser services (core, ingestion, AI) | A reasonable middle ground. Rejected because the contexts identified in v1 have different owners of data and different scaling needs; merging them again would blur the ownership rules that are the point of the exercise. |
| Serverless functions (Lambda) | Cold starts hurt freshness and SSE; vendor lock-in and cost; free-tier hosting would be harder. |
