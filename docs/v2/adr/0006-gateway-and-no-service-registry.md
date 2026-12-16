# ADR 0006: Spring Cloud Gateway, and no service registry

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

The web app needs one origin and one place for edge concerns (TLS termination behind Caddy or an
Ingress, JWT check, rate limits, CORS, header hygiene). Services must find each other. The classic
Spring Cloud answer adds Eureka for discovery and Config Server for configuration.

## Decision

- **Spring Cloud Gateway (WebFlux)** is the only public entry point. It routes `/api/<service>/**`,
  validates JWTs against identity's JWKS, applies per-user and per-IP token-bucket rate limits in
  **Redis**, strips client-supplied identity headers, and adds the request ID ([06](../06-api-contracts.md)).
- **No service registry.** Services address each other by DNS names that the platform already
  provides: compose service names locally and on the VM, Kubernetes `Service` names in a cluster
  (`http://matching-service:8084`). Load balancing is done by the platform (kube-proxy) or not needed
  (one replica on the VM).
- **No Config Server.** Configuration comes from environment variables, Kubernetes ConfigMaps and
  Secrets ([10](../10-deployment.md#configuration-and-secrets)).
- Resilience (timeouts, retries for idempotent calls, circuit breakers) lives in the HTTP clients via
  Resilience4j, not in a mesh.

## Consequences

- Fewer moving parts: no Eureka cluster to run, secure and keep healthy.
- Service URLs are configuration; moving a service means changing an environment variable.
- No client-side load balancing across replicas outside Kubernetes; acceptable because the VM runs
  one replica per service.
- The gateway is a single point of failure on the VM; in Kubernetes it runs two replicas with a PDB.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Eureka + Spring Cloud LoadBalancer | Duplicates what DNS and Kubernetes provide; more infrastructure. |
| Consul | Same, plus a separate cluster to operate. |
| Service mesh (Istio, Linkerd) | mTLS and traffic policy are attractive, but the resource cost and complexity are far beyond a free VM. |
| Nginx/Caddy as the API gateway | Fine for routing and TLS (Caddy does TLS in front), but JWT validation, per-user rate limits and header rules are easier to test in Spring. |
| No gateway, SPA calls services directly | Exposes every service, multiplies CORS and auth surfaces. |
