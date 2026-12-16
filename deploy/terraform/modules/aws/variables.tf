variable "name" {
  description = "Prefix for every resource name."
  type        = string
  default     = "jobradar"
}

variable "vpc_cidr" {
  description = "VPC address range; two public and two private /20 subnets are carved from it."
  type        = string
  default     = "10.40.0.0/16"
}

variable "availability_zones" {
  description = "Exactly two availability zones."
  type        = list(string)

  validation {
    condition     = length(var.availability_zones) == 2
    error_message = "Give exactly two availability zones."
  }
}

variable "domain" {
  description = "Public host name served by the load balancer."
  type        = string
}

variable "certificate_arn" {
  description = "ACM certificate for var.domain, in the same region (created and validated out of band)."
  type        = string
}

variable "image_registry" {
  description = "Registry and namespace of the service images."
  type        = string
  default     = "ghcr.io/seif242004/jobradar"
}

variable "image_tag" {
  description = "Immutable image tag to run (release version or short commit SHA)."
  type        = string
}

variable "jwt_issuer" {
  description = "Issuer claim of the access tokens."
  type        = string
  default     = "https://jobradar.dev"
}

# --- Sizing -------------------------------------------------------------------------------------

variable "services" {
  description = <<-EOT
    Fargate services. secret_keys are read from the Secrets Manager secret jobradar/<service>, whose
    value is a JSON object put there out of band; Terraform creates only the empty secret.
  EOT
  type = map(object({
    port        = number
    cpu         = number
    memory      = number
    desired     = number
    database    = optional(bool, true)
    public      = optional(bool, false)
    health_path = optional(string, "/actuator/health/readiness")
    s3_bucket   = optional(string)
    env         = optional(map(string), {})
    secret_keys = optional(list(string), ["DB_PASSWORD", "SERVICE_CLIENT_SECRET"])
    spring_boot = optional(bool, true)
  }))
}

variable "db_instance_class" {
  description = "RDS instance class. db.t4g.micro is the smallest that runs pgvector comfortably."
  type        = string
  default     = "db.t4g.micro"
}

variable "db_allocated_storage_gb" {
  description = "RDS storage in GB."
  type        = number
  default     = 20
}

variable "db_multi_az" {
  description = "Standby in a second AZ (doubles the RDS cost)."
  type        = bool
  default     = false
}

variable "redis_node_type" {
  description = "ElastiCache node type."
  type        = string
  default     = "cache.t4g.micro"
}

variable "create_msk_serverless" {
  description = <<-EOT
    true: Amazon MSK Serverless (IAM authentication only, so the services need the aws-msk-iam-auth
    SASL client on the classpath). false: bring your own Kafka through kafka_bootstrap_servers.
  EOT
  type        = bool
  default     = true
}

variable "kafka_bootstrap_servers" {
  description = "Bootstrap servers of an existing Kafka when create_msk_serverless is false."
  type        = string
  default     = ""
}

variable "monthly_budget_usd" {
  description = "AWS Budgets alert threshold in USD."
  type        = number
  default     = 50
}

variable "budget_alert_email" {
  description = "Where the budget alerts are sent."
  type        = string
}

variable "log_retention_days" {
  description = "CloudWatch log retention."
  type        = number
  default     = 14
}

variable "tags" {
  description = "Extra tags on every resource."
  type        = map(string)
  default     = {}
}
