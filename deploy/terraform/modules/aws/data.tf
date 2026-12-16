# Managed data stores. Every one sits in the private subnets behind the "data" security group.
# COST: RDS, ElastiCache and MSK Serverless are billed per hour whether JobRadar is used or not.

data "aws_caller_identity" "current" {}
data "aws_region" "current" {}

# --- PostgreSQL 17 (pgvector is available on RDS; CREATE EXTENSION vector in jobradar_matching) --

resource "aws_db_subnet_group" "this" {
  name       = "${var.name}-db"
  subnet_ids = aws_subnet.private[*].id
}

resource "aws_db_parameter_group" "this" {
  name   = "${var.name}-pg17"
  family = "postgres17"

  # Force TLS for every connection (the chart and task env use sslmode=require).
  parameter {
    name  = "rds.force_ssl"
    value = "1"
  }
}

resource "aws_db_instance" "this" {
  identifier            = "${var.name}-postgres"
  engine                = "postgres"
  engine_version        = "17"
  instance_class        = var.db_instance_class
  allocated_storage     = var.db_allocated_storage_gb
  max_allocated_storage = var.db_allocated_storage_gb * 5
  storage_type          = "gp3"
  storage_encrypted     = true
  username              = "jobradar_admin"
  # RDS generates the master password and keeps it in Secrets Manager: it never enters Terraform state.
  manage_master_user_password  = true
  db_subnet_group_name         = aws_db_subnet_group.this.name
  parameter_group_name         = aws_db_parameter_group.this.name
  vpc_security_group_ids       = [aws_security_group.data.id]
  multi_az                     = var.db_multi_az
  publicly_accessible          = false
  backup_retention_period      = 7
  deletion_protection          = true
  skip_final_snapshot          = false
  final_snapshot_identifier    = "${var.name}-postgres-final"
  performance_insights_enabled = true
  auto_minor_version_upgrade   = true
}

# --- Redis (gateway rate limits, llm-gateway response cache) -----------------------------------

resource "aws_elasticache_subnet_group" "this" {
  name       = "${var.name}-redis"
  subnet_ids = aws_subnet.private[*].id
}

resource "aws_elasticache_replication_group" "this" {
  replication_group_id       = "${var.name}-redis"
  description                = "JobRadar rate limits and LLM response cache"
  engine                     = "redis"
  engine_version             = "7.1"
  node_type                  = var.redis_node_type
  num_cache_clusters         = 1
  port                       = 6379
  subnet_group_name          = aws_elasticache_subnet_group.this.name
  security_group_ids         = [aws_security_group.data.id]
  at_rest_encryption_enabled = true
  # "preferred" accepts TLS and plain clients while the services move to rediss:// URLs.
  transit_encryption_enabled = true
  transit_encryption_mode    = "preferred"
  automatic_failover_enabled = false
}

# --- Kafka: MSK Serverless (IAM auth) ------------------------------------------------------------

resource "aws_msk_serverless_cluster" "this" {
  count        = var.create_msk_serverless ? 1 : 0
  cluster_name = "${var.name}-kafka"

  vpc_config {
    subnet_ids         = aws_subnet.private[*].id
    security_group_ids = [aws_security_group.data.id]
  }

  client_authentication {
    sasl {
      iam {
        enabled = true
      }
    }
  }
}

locals {
  kafka_bootstrap = var.create_msk_serverless ? aws_msk_serverless_cluster.this[0].bootstrap_brokers_sasl_iam : var.kafka_bootstrap_servers
}

# --- S3: tailored CV PDFs and ranker model artifacts --------------------------------------------

resource "aws_s3_bucket" "this" {
  for_each = toset(["cv", "models"])
  bucket   = "${var.name}-${each.key}-${data.aws_caller_identity.current.account_id}"
}

resource "aws_s3_bucket_public_access_block" "this" {
  for_each                = aws_s3_bucket.this
  bucket                  = each.value.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_server_side_encryption_configuration" "this" {
  for_each = aws_s3_bucket.this
  bucket   = each.value.id

  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

resource "aws_s3_bucket_versioning" "this" {
  for_each = aws_s3_bucket.this
  bucket   = each.value.id

  versioning_configuration {
    status = "Enabled"
  }
}

# --- Cost guard ---------------------------------------------------------------------------------

resource "aws_budgets_budget" "this" {
  name         = "${var.name}-monthly"
  budget_type  = "COST"
  limit_amount = tostring(var.monthly_budget_usd)
  limit_unit   = "USD"
  time_unit    = "MONTHLY"

  notification {
    comparison_operator        = "GREATER_THAN"
    threshold                  = 50
    threshold_type             = "PERCENTAGE"
    notification_type          = "ACTUAL"
    subscriber_email_addresses = [var.budget_alert_email]
  }

  notification {
    comparison_operator        = "GREATER_THAN"
    threshold                  = 100
    threshold_type             = "PERCENTAGE"
    notification_type          = "FORECASTED"
    subscriber_email_addresses = [var.budget_alert_email]
  }
}
