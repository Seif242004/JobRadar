# Module `aws` — COSTS MONEY

> **Every resource here is billed while it exists, used or not.** Rough monthly figures in
> eu-central-1 for the defaults: NAT gateway ~USD 35 + traffic, ALB ~USD 20, RDS db.t4g.micro
> ~USD 15, ElastiCache cache.t4g.micro ~USD 15, MSK Serverless ~USD 100+ (cluster hours and
> partitions), Fargate for 12 services ~USD 100–200, plus CloudWatch and Secrets Manager. It exists
> to show how the same images run on managed AWS services, and is validated, not applied.

What it creates:

| File | Resources |
| --- | --- |
| `network.tf` | VPC, 2 public + 2 private subnets, internet gateway, one NAT gateway, security groups (internet → ALB → tasks → data) |
| `data.tf` | RDS PostgreSQL 17 (encrypted, TLS forced, master password managed by RDS), ElastiCache Redis 7.1, MSK Serverless (IAM auth), S3 buckets `cv` and `models` (private, encrypted, versioned), AWS Budgets alerts |
| `ecs.tf` | ECS cluster, Service Connect namespace, one task definition and service per entry of `var.services` (Graviton, private subnets, circuit-breaker rollback), CloudWatch log groups, empty Secrets Manager secrets, ALB with HTTPS listener and `/api/*` rule |
| `iam.tf` | Task execution role (pull, logs, read secrets) and one task role per service (S3 bucket, MSK topics and groups) |

Inputs that must be prepared out of band: an ACM certificate for the domain, the values of the
Secrets Manager secrets, and the per-service databases (see [../../README.md](../../README.md)).
