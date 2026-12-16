# Module `oracle-free-vm`

One Oracle Cloud **Always Free** Ampere A1 VM (Arm, up to 4 OCPUs / 24 GB, Ubuntu 24.04) running the
full JobRadar compose stack behind Caddy. It creates a VCN with one public subnet, a security list
that opens 80/443 to everyone and 22 to `admin_cidr` only, the VM with a cloud-init script, and a
budget that emails on the first cent of spend.

Variable validations keep the shape inside the free allowance (≤ 4 OCPUs, ≤ 24 GB, boot volume
≤ 200 GB). No secret goes through Terraform: cloud-init runs `deploy/scripts/init-env.sh` on the VM,
which generates the database, Redis, S3 and client secrets there. Add LLM or Google keys afterwards:

```bash
ssh ubuntu@<public_ip>
nano /opt/jobradar/.env            # paste keys; the file is chmod 600
cd /opt/jobradar && docker compose --env-file .env -f deploy/compose/compose.yml --profile edge up -d
```

Known limits: Oracle can reclaim idle Always Free instances (the ingestion schedule keeps this one
busy), and A1 capacity is sometimes unavailable in a region: retry `apply` later or try another
availability domain. Use it through [`environments/oracle-free`](../../environments/oracle-free).
