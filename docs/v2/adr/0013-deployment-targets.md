# ADR 0013: Deployment targets

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

v1 ran on AWS ECS Fargate with Terraform, guarded by a 5 USD budget alarm. v2 has 11 deployables
plus Kafka, Postgres, Redis, MinIO and an observability stack; on AWS that is no longer near free
(EKS control plane, MSK, NAT, RDS). The product must cost nothing to run, and the repository should
still show Kubernetes and infrastructure-as-code skills.

## Decision

One set of images, four targets ([10](../10-deployment.md)):

1. **Docker Compose locally**, infra-only or full stack, for development and demos.
2. **Docker Compose on one Always Free VM** (Oracle Cloud Ampere A1, Arm) behind Caddy: the real
   deployment. Images are multi-arch (amd64 and arm64).
3. **Helm chart** (`deploy/helm/jobradar`) for any Kubernetes; installed on kind in CI to prove it.
4. **AWS reference** with Terraform (`deploy/terraform/aws`): EKS, RDS, MSK, ElastiCache, S3; validated
   with `plan`, never applied by default because it costs money.

## Consequences

- Zero running cost for the owner and friends.
- Compose on one VM has no high availability and short restarts during deploys; accepted and stated.
- Two deployment descriptions (compose and Helm) must stay in step; both are generated from the same
  per-service settings where possible and exercised in CI.
- The Kubernetes and AWS paths demonstrate the scale-out design without paying for it.
- Dependence on Oracle's free tier terms; mitigated by reproducible provisioning and tested backups.

## Alternatives considered

| Option | Why not |
| --- | --- |
| AWS as in v1 | Monthly cost well above zero for this shape. |
| Free PaaS tiers (Render, Railway, Fly) | Free tiers sleep, cap memory far below 11 JVMs, or have been reduced over time; Kafka and Postgres would need separate free services. |
| k3s on the free VM instead of compose | Viable and closer to production; costs ~500 MB more and adds operational work. Kept as an option since the Helm chart supports it. |
| Managed Kubernetes free tiers | Control planes are free on some clouds, but worker nodes and load balancers are not. |
