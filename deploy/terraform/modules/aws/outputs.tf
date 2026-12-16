output "alb_dns_name" {
  description = "Create a CNAME (or Route 53 alias) from var.domain to this name."
  value       = aws_lb.this.dns_name
}

output "rds_endpoint" {
  description = "PostgreSQL host. Create the per-service roles and databases with deploy/compose/postgres/10-create-service-databases.sh."
  value       = aws_db_instance.this.address
}

output "rds_master_secret_arn" {
  description = "Secrets Manager secret holding the generated RDS master password."
  value       = aws_db_instance.this.master_user_secret[0].secret_arn
}

output "redis_endpoint" {
  value = aws_elasticache_replication_group.this.primary_endpoint_address
}

output "kafka_bootstrap_servers" {
  value = local.kafka_bootstrap
}

output "buckets" {
  value = { for k, b in aws_s3_bucket.this : k => b.bucket }
}

output "service_secret_names" {
  description = "Secrets to fill with put-secret-value before the services can start."
  value       = { for k, s in aws_secretsmanager_secret.service : k => s.name }
}
