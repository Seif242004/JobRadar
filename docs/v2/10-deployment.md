# 10. Deployment

One set of container images, three ways to run them ([ADR 0013](adr/0013-deployment-targets.md)):

| Target | What | Cost | Used for |
| --- | --- | --- | --- |
| Docker Compose on a laptop | infra only, or the full stack | 0 | development, demos |
| Docker Compose on one free VM | full stack behind Caddy | 0 (Always Free shapes only) | the real deployment for the owner and invited friends |
| Kubernetes with the Helm chart | any cluster (kind, k3s, EKS) | 0 on kind/k3s | proving the chart; the scale-out path |
| AWS via Terraform | VPC, EKS, RDS, … | **costs money** | reference only; validated with `terraform plan`, never applied by default |

Images are built by Jib (no Dockerfile, non-root user `1000:1000`, base `eclipse-temurin:21-jre-alpine`)
for `linux/amd64` and `linux/arm64`, and pushed to GHCR as `ghcr.io/seif242004/jobradar/<service>`
([11](11-ci-cd.md)). The ranker image is built from its own Dockerfile (Python 3.12 slim, CPU-only PyTorch).

## Local development

Files live in `deploy/compose/`.

| File | Starts |
| --- | --- |
| `docker-compose.infra.yml` | PostgreSQL 17 + pgvector (one database and role per service, created by an init script), Kafka (KRaft, single node), Redis, MinIO, Kafka UI, Mailpit |
| `docker-compose.yml` | everything above plus the 10 Spring Boot apps, the ranker and the web app |
| `docker-compose.observability.yml` | OpenTelemetry Collector, Prometheus, Tempo, Loki, Grafana with the dashboards from `deploy/observability/` |

```bash
cp .env.example .env                          # fill only what you need; everything has a local default
docker compose -f deploy/compose/docker-compose.infra.yml up -d
./mvnw -pl services/matching-service spring-boot:run   # run one service from the IDE or CLI
cd frontend && npm run dev                    # or npm run dev:mock (VITE_API_MOCK=true) for no backend at all

# full stack from locally built images
./mvnw -Pfast package jib:dockerBuild
docker compose -f deploy/compose/docker-compose.yml --profile observability up -d
```

With no LLM key set, the llm-gateway falls back to the `MockProvider` (and to Ollama if one is
running), so the whole system works offline.

## Free-tier hosting: one Always Free VM

The default production target is a single **Oracle Cloud Always Free** Ampere A1 VM (Arm, 2 OCPUs
and 12 GB RAM, the whole free allowance since Oracle halved it on June 15, 2026; Ubuntu 24.04),
running the compose stack. Step-by-step setup with no terminal: [19](19-oracle-free-deploy.md). Nothing on the
account is upgraded to a paid shape, block volumes stay inside the free storage allowance, and a
budget alert is set so any charge is noticed at once.

```mermaid
flowchart LR
  I((Internet)) -->|443| C[Caddy<br/>TLS via Let's Encrypt]
  C -->|/| WEB[web static files]
  C -->|/api| GW[gateway :8080]
  GW --> SVC[10 services + ranker]
  SVC --> PG[(Postgres)] & K[(Kafka)] & R[(Redis)] & M[(MinIO)]
  SVC --> OT[OTel Collector → Grafana stack]
```

| Budget (12 GB + 4 GB swap) | Memory limit |
| --- | --- |
| 9 servlet services + gateway (`-XX:MaxRAMPercentage=75`) | 9 × 512 MB, matching 640 MB |
| Kafka, Postgres, Redis, MinIO | 1 GB, 768 MB, 256 MB, 256 MB |
| Ranker, web, Caddy | 768 MB, 64 MB, 128 MB |
| Headroom for the OS and page cache | ~3.5 GB |

The observability stack (`compose.observability.yml`, about 1.5 GB more) is left off on the free VM.

- Only ports 80/443 (and SSH from the owner's IP) are open in the VCN security list and in `ufw`.
  Postgres, Kafka and Redis bind to the compose network only.
- A free DNS name (a DuckDNS subdomain or the owner's domain) points at the VM.
- Backups: nightly `pg_dumpall` piped through `age` encryption into a free object-storage bucket on
  the same account; restore is tested monthly with `deploy/compose/restore.sh`.
- Idle reclaim: Oracle may reclaim an Always Free VM when, over 7 days, CPU (95th percentile),
  network *and* memory use all stay under 20%. The stack holds well over 20% of the 12 GB in memory
  at all times, so the memory test alone keeps it from counting as idle; nothing artificial is
  run to fake load. The VM is reproducible from `deploy/oracle/cloud-init.yaml` (or
  `deploy/terraform/modules/oracle-free-vm`), so losing it costs a restore, not a rebuild.
- Deploys are automatic: `jobradar-update.timer` checks every 5 minutes for the newest commit whose
  *Images* workflow passed and moves the VM to exactly that commit's images.

## Kubernetes with the Helm chart

`deploy/helm/jobradar` deploys the application tier; stateful infrastructure is either external
(managed services) or installed by operators: CloudNativePG for Postgres, Strimzi for Kafka.

- One `Deployment` + `Service` per entry in `values.yaml > services`, rendered from a single template,
  so adding a service is a values change. Each gets `ServiceAccount`, `ConfigMap`, resource requests
  and limits, and probes on `/actuator/health/liveness` and `/actuator/health/readiness`
  (`/healthz` for the ranker).
- `HorizontalPodAutoscaler` for ingestion, matching and llm-gateway (CPU, and Kafka consumer lag via
  KEDA when it is installed). Matching never runs more replicas than `jobradar.match.v1` partitions.
- `PodDisruptionBudget` (`minAvailable: 1`) for every service with more than one replica.
- `NetworkPolicy`: default deny; ingress only to the gateway and web; llm-gateway accepts traffic
  only from profile, matching, tailoring and agent; ranker only from matching.
- `Ingress` with cert-manager for TLS; the gateway is the only backend behind `/api`.
- `values-kind.yaml` runs the chart in CI on kind with in-cluster Postgres and Kafka;
  `values-aws.yaml` points at RDS, MSK and ElastiCache.

```bash
helm upgrade --install jobradar deploy/helm/jobradar -n jobradar --create-namespace \
  -f deploy/helm/jobradar/values-kind.yaml --set image.tag=2.0.0
```

## AWS reference (optional, costs money)

`deploy/terraform/aws` describes how the same chart would run on AWS: VPC with private subnets, EKS
with a managed node group, RDS for PostgreSQL with pgvector, Amazon MSK, ElastiCache for Redis, S3,
Secrets Manager read by External Secrets Operator, and an IAM role for GitHub Actions through OIDC (no
stored keys, as in v1). It is kept as a reference design and checked with `terraform fmt`,
`validate` and `plan` in CI; it is never applied by default because EKS, MSK and NAT gateways all
cost money.

## Environments

| Environment | Where | LLM | Data |
| --- | --- | --- | --- |
| `local` | laptop compose | Mock or Ollama | seed fixtures |
| `ci` | GitHub runner, Testcontainers, kind | Mock | per-test containers |
| `demo` | free VM, separate compose project | free tiers only, small budget | synthetic users |
| `prod` | free VM | free tiers first, per-user budget | real invited users |

Spring profiles carry the differences; the images are identical in every environment.

## Configuration and secrets

- Configuration is environment variables with safe local defaults in `application.yml`; secrets
  (LLM keys, Gmail OAuth client secret, JWT key-encryption key, database passwords, Telegram bot
  token) have **no** default and are listed in `.env.example` with empty values.
- `.env` is git-ignored. On the VM it is `chmod 600`, owned by the deploy user, and edited only over
  SSH. In Kubernetes, secrets are `Secret` objects created out of band or synced by External Secrets
  from a secret manager; the chart only references them by name.
- Per-user secrets (Gmail refresh tokens) are never in configuration: they are encrypted in the
  secret store and referenced by `gmail_link.token_ref` ([12](12-observability-and-security.md)).
- CI scans every push with gitleaks; a leaked key is rotated, not just deleted from history.

## Database migrations

- Flyway runs at service start (`V<n>__<what>.sql` in each service). Flyway's lock makes concurrent
  starts of two replicas safe.
- Every schema change is **expand, migrate, contract** across releases: add the nullable column or new
  table, deploy code that writes both, backfill, deploy code that reads the new shape, and drop the
  old one in a later release. A migration never renames or drops something the previous release still
  uses, so a rollback to N-1 always works.
- Large backfills run as a batched job, not inside the migration transaction.

## Zero-downtime rollouts

- Kubernetes: `RollingUpdate` with `maxUnavailable: 0`, `maxSurge: 1`; a pod receives traffic only
  when readiness passes (database and Kafka reachable). `server.shutdown=graceful` with a 30 s timeout
  and a 5 s `preStop` sleep let in-flight requests finish after the endpoint is removed.
- Kafka consumers use the cooperative-sticky assignor, so a rolling restart moves only the
  partitions of the stopping pod; at-least-once delivery plus idempotent consumers make the hand-off
  safe ([05](05-events.md)).
- The outbox means a service killed mid-request loses no events: incomplete publications are
  resubmitted at the next start.
- Single VM: `docker compose up -d <service>` restarts one service at a time; the gateway's retry on
  idempotent GETs hides most of the gap, but a restart is a few seconds of errors for that service.
  That is accepted for a friends-only deployment and is the honest difference from the Kubernetes path.
- Rollback: redeploy the previous image tag (images are immutable, tagged with version and commit SHA).
