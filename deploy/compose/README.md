# Docker Compose

Three files, one project name (`jobradar`), one `.env` at the repository root
([docs/v2/10-deployment.md](../../docs/v2/10-deployment.md)).

| File | Starts | Memory limits |
| --- | --- | --- |
| `compose.infra.yml` | PostgreSQL 17 + pgvector (one database and role per service), Kafka 4.1 (KRaft) + topic init, Redis 7, S3 store + bucket init, Mailpit; Kafka UI with `--profile tools` | ~2.4 GB |
| `compose.yml` | includes the infra file, plus the 10 Spring Boot services, the ranker and the web app; Caddy with `--profile edge` | ~8.5 GB in total |
| `compose.observability.yml` | OpenTelemetry Collector, Prometheus, Tempo, Loki, Grafana (configs in `../observability`) | ~1.6 GB |

Use the Makefile at the root rather than typing these:

```bash
make env          # .env from .env.example, every local secret generated with openssl
make up-infra     # infra only: run the services from the IDE against localhost ports
make build        # Jib images of the Java services (tag "local"), ranker and web images
make up           # whole system on http://localhost:3000 (gateway on :8080)
make up-obs       # whole system + Grafana on http://localhost:3001
make down         # stop everything; volumes are kept (make clean removes them)
```

Raw commands, from the repository root:

```bash
docker compose --env-file .env -f deploy/compose/compose.infra.yml up -d
docker compose --env-file .env -f deploy/compose/compose.yml up -d
docker compose --env-file .env -f deploy/compose/compose.yml -f deploy/compose/compose.observability.yml up -d
```

## What the init steps do

- `postgres/10-create-service-databases.sh` runs once on an empty volume: role `jobradar_<name>`
  owning database `jobradar_<name>` for each of the ten database-backed services, `PUBLIC` access
  revoked, `CREATE EXTENSION vector` in `jobradar_matching` (pgvector is not a trusted extension, so a
  service's Flyway migration cannot create it). Passwords come from `<NAME>_DB_PASSWORD`.
- `kafka-init` runs `kafka/create-topics.sh`: the seven topics of
  `platform/jobradar-contracts/.../Topics.java` with the partitions and retention of
  [docs/v2/05-events.md](../../docs/v2/05-events.md) (`jobradar.user.v1` compacted), and a `.dlt`
  for each with the same partition count. Auto topic creation is off on the broker.
- `minio-init` creates the `jobradar-cv` and `jobradar-models` buckets with the AWS CLI.

## Object storage: why the `minio` service runs SeaweedFS

MinIO stopped publishing community images in 2025, so the S3 store defaults to SeaweedFS
(Apache-2.0) with its S3 gateway on port 8333. The compose service keeps the name `minio` used in
the design docs, and the services see only `S3_ENDPOINT`, the bucket and the key pair, so any S3 API
works (path-style addressing). To use a MinIO image you already have, set `S3_IMAGE` and adjust the
command in `compose.infra.yml`.

## Docker Hub rate limits

Anonymous pulls from Docker Hub are limited per IP. Two ways around it:

1. Official images (`redis`, `caddy`, and `eclipse-temurin` for Jib) through Google's mirror:
   `DOCKER_LIBRARY=mirror.gcr.io/library` in `.env`, and
   `./mvnw ... jib:dockerBuild -Djib.from.image=mirror.gcr.io/library/eclipse-temurin:21-jre`.
2. Every image: add `"registry-mirrors": ["https://mirror.gcr.io"]` to `/etc/docker/daemon.json`
   (Docker Desktop: Settings > Docker Engine) and restart Docker. `pgvector/pgvector`,
   `apache/kafka` and the Grafana images are served from the mirror's cache when it has them.

Every image is also overridable (`POSTGRES_IMAGE`, `KAFKA_IMAGE`, `S3_IMAGE`, `MAILPIT_IMAGE`,
`PROMETHEUS_IMAGE`, `GRAFANA_IMAGE`, ...) for a private registry.

## Ports (all on 127.0.0.1)

| Port | What |
| --- | --- |
| 3000 | web app (nginx; proxies `/api` to the gateway) |
| 8080 | gateway |
| 5432 / 9092 / 6379 / 8333 | Postgres / Kafka (`localhost:9092` for host tools) / Redis / S3 |
| 8025 / 1025 | Mailpit UI / SMTP |
| 8180 | Kafka UI (`--profile tools`) |
| 3001 / 9090 / 4317-4318 | Grafana / Prometheus / OTLP for a service run from the IDE |

The individual services are not published: reach them through the gateway, or with
`docker compose exec <service> curl localhost:<port>/actuator/health`.

## Free VM (`--profile edge`)

On the Always Free VM ([../terraform/oracle-free-vm](../terraform/oracle-free-vm)) cloud-init runs
`make env` and `docker compose --profile edge up -d`. Caddy (`caddy/Caddyfile`) is then the only
container listening on 0.0.0.0: it gets a Let's Encrypt certificate for `JOBRADAR_DOMAIN`, sends
`/api/*` to the gateway and everything else to the web app.
