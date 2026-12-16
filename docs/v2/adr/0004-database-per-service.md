# ADR 0004: Database per service

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

v1 had one schema shared by all modules. With independent services, a shared schema would let one
service's migration break another and would make ownership of data unclear (who may write `match`?).

## Decision

Each service owns one PostgreSQL database (`jobradar_<service>`) with its own login role that can
connect only to that database. Migrations are Flyway scripts inside the service. No cross-database
joins or foreign keys; other services' data is reached through events (local projections, such as
matching's `user_matching_profile`) or HTTP queries ([04](../04-data-model.md)). One Postgres
cluster hosts all databases to save resources; the isolation is logical, enforced by roles.

## Consequences

- A service can change its schema freely as long as its API and events stay compatible.
- pgvector is enabled only where used (matching).
- Reporting across services needs events or API composition, not SQL joins; outcome analytics are
  computed inside application-service from its own history for this reason.
- Deleting a user requires a fan-out (`user.deleted`) instead of one cascade.
- A single cluster is a shared failure and capacity domain; moving a hot service to its own instance
  later needs only a connection-string change.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Shared database, schema per service | Easy to break the rule with a cross-schema join; roles can restrict it, but the temptation and coupling remain. |
| Shared schema (v1) | Couples every service's migrations; no ownership. |
| A different store per service (Mongo, etc.) | No need: Postgres with pgvector and JSONB covers every service, and one engine is cheaper to operate. |
