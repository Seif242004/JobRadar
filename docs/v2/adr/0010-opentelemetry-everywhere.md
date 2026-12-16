# ADR 0010: OpenTelemetry everywhere

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

One user action crosses the gateway, several services, Kafka and an LLM provider. v1 had logs only.
Without correlation, "why didn't I get a push for this posting?" is unanswerable.

## Decision

- Traces: OpenTelemetry via `spring-boot-starter-opentelemetry` (Micrometer Observation bridged to
  OTel) in every Java service and OTel's Python instrumentation in the ranker; OTLP to an OpenTelemetry
  Collector; Tempo as the trace store. W3C `traceparent` in HTTP and Kafka headers.
- Metrics: Micrometer with the Prometheus registry (`/actuator/prometheus`), plus span metrics from the
  collector; Prometheus scrapes, Grafana shows.
- Logs: structured JSON with trace and span IDs, shipped to Loki.
- Grafana for dashboards and alerts, with links from logs to traces and from metrics to exemplars
  ([12](../12-observability-and-security.md)).

## Consequences

- Vendor-neutral: the collector can export to any backend (Grafana Cloud's free tier, Honeycomb,
  Jaeger) without code changes.
- The stack (collector, Tempo, Prometheus, Loki, Grafana) costs about 2 GB of RAM on the VM; it runs as
  an optional compose profile locally.
- Async hand-offs (outbox after commit, virtual threads) need explicit context propagation, handled
  once in the starter.
- Cardinality discipline is required (no per-user metric labels).

## Alternatives considered

| Option | Why not |
| --- | --- |
| Logs only with a request ID | Cannot show timing across Kafka hops or where latency is spent. |
| Zipkin / Brave | Works with Micrometer, but OTel is the industry standard and covers Python too. |
| ELK stack | Elasticsearch is too heavy for the VM; Loki indexes labels only and is cheap. |
| A commercial APM agent | Costs money and is vendor-specific. |
