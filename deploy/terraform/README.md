# Terraform

| Path | What | Cost |
| --- | --- | --- |
| [`modules/oracle-free-vm`](modules/oracle-free-vm) | One Oracle Cloud Always Free Ampere A1 VM running the compose stack behind Caddy, its VCN, and a budget alert on the first cent | **0** (Always Free shapes only, enforced by variable validation) |
| [`modules/aws`](modules/aws) | VPC, ECS on Fargate, ALB, RDS for PostgreSQL, MSK Serverless, ElastiCache, S3, Secrets Manager, Budgets | **costs money** (see below) |
| [`environments/oracle-free`](environments/oracle-free) | The real deployment: uses `oracle-free-vm` | 0 |
| [`environments/aws-reference`](environments/aws-reference) | Reference wiring of the AWS module for every service | **costs money** |

> **The AWS module is a reference design. Applying it creates resources that are billed by the
> hour: a NAT gateway, an Application Load Balancer, RDS, ElastiCache, MSK Serverless and about a
> dozen Fargate tasks — roughly USD 250–400 a month with zero users. Nothing in this repository
> applies it: CI runs `fmt` and `validate` only. Do not run `terraform apply` there unless you
> mean to pay for it, and run `terraform destroy` as soon as you are done.**

## Checks (what CI runs)

```bash
terraform fmt -recursive -check deploy/terraform
for env in deploy/terraform/environments/*; do
  terraform -chdir="$env" init -backend=false -input=false
  terraform -chdir="$env" validate
done
```

The provider lock files are not committed yet; create them for the platforms you use with
`terraform -chdir=<env> providers lock -platform=linux_amd64 -platform=linux_arm64 -platform=darwin_arm64`.

## Remote state

Both environments declare an empty `backend "s3" {}` and read its settings from a git-ignored
`backend.hcl` (see each `backend.hcl.example`):

- `oracle-free`: an OCI Object Storage bucket through its S3-compatible endpoint (the Always Free
  tier includes 20 GB). Credentials are an OCI "Customer Secret Key" exported as
  `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` in your shell.
- `aws-reference`: an S3 bucket with versioning and encryption; Terraform ≥ 1.10 locks with a lock
  file in the bucket (`use_lockfile = true`), so no DynamoDB table is needed.

`terraform init` without `-backend-config` fails on purpose, so state is never written locally by
accident. For a throwaway local state, run `terraform init -backend=false` and `plan` only.

## Deploying the free VM

1. Create an Oracle Cloud account (Always Free), an API signing key in the console and
   `~/.oci/config`; point a free DNS name (for example DuckDNS) at nothing yet.
2. `cd deploy/terraform/environments/oracle-free && cp terraform.tfvars.example terraform.tfvars`
   and fill in the OCIDs, your SSH public key, your IP and the domain.
3. `terraform init -backend-config=backend.hcl && terraform plan -out tfplan`, read the plan,
   then `terraform apply tfplan`.
4. Point the DNS name at the `public_ip` output. cloud-init installs Docker, clones the repository,
   generates `.env` on the VM and starts `docker compose --profile edge`; Caddy then obtains the
   certificate. Follow it with `ssh ubuntu@<ip> tail -f /var/log/cloud-init-output.log`.

No secret passes through Terraform: the OCIDs and the SSH public key are identifiers, local secrets
are generated on the VM, and provider keys are pasted into `/opt/jobradar/.env` over SSH.

## The AWS reference in brief

- Private subnets for every task and data store; the ALB is the only public entry (`/api/*` →
  gateway, the rest → web), TLS with an ACM certificate you create.
- ECS Service Connect gives each task its short name (`http://identity-service:8081`), so the
  services run with the same configuration as in compose and Kubernetes.
- Secrets Manager holds one JSON secret per service, created empty by Terraform and filled with
  `aws secretsmanager put-secret-value`; the RDS master password is generated and kept by RDS
  (`manage_master_user_password`), so no secret is ever in the state.
- After the first apply, create the per-service roles and databases by running
  `deploy/compose/postgres/10-create-service-databases.sh` against the RDS endpoint (from a one-off
  ECS task or a bastion) with the master secret.
- MSK Serverless accepts IAM authentication only: the Java services then need the
  `aws-msk-iam-auth` SASL client and `SASL_SSL` settings in a `prod-aws` Spring profile, and the
  ranker needs the equivalent for its Kafka client. Set `create_msk_serverless = false` and pass
  `kafka_bootstrap_servers` to use another Kafka.
