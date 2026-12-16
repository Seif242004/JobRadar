# ============================================================================================
#  WARNING: THIS COSTS MONEY. NAT gateway, ALB, RDS, ElastiCache, MSK Serverless and Fargate are
#  all billed by the hour, roughly USD 250-400 a month even with no users. It is a reference
#  design, validated in CI with fmt/validate (and plan when credentials exist). Never apply it by
#  accident; read ../../modules/aws/README.md first.
# ============================================================================================
terraform {
  required_version = ">= 1.6"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = ">= 6.0, < 7.0"
    }
  }

  # S3 state with native lock files (Terraform >= 1.10); values in backend.hcl (git-ignored).
  backend "s3" {}
}

provider "aws" {
  region = var.region

  default_tags {
    tags = {
      Project     = "jobradar"
      Environment = "aws-reference"
      ManagedBy   = "terraform"
    }
  }
}

module "jobradar" {
  source = "../../modules/aws"

  availability_zones = ["${var.region}a", "${var.region}b"]
  domain             = var.domain
  certificate_arn    = var.certificate_arn
  image_tag          = var.image_tag
  budget_alert_email = var.budget_alert_email

  services = {
    gateway = {
      port        = 8080
      cpu         = 512
      memory      = 1024
      desired     = 2
      database    = false
      public      = true
      health_path = "/actuator/health/readiness"
      secret_keys = ["REDIS_URL"]
      env = {
        IDENTITY_URL      = "http://identity-service:8081"
        PROFILE_URL       = "http://profile-service:8082"
        INGESTION_URL     = "http://ingestion-service:8083"
        MATCHING_URL      = "http://matching-service:8084"
        TAILORING_URL     = "http://tailoring-service:8085"
        APPLICATION_URL   = "http://application-service:8086"
        NOTIFICATION_URL  = "http://notification-service:8087"
        LLM_GATEWAY_URL   = "http://llm-gateway:8088"
        AGENT_URL         = "http://agent-service:8089"
        GATEWAY_USER_RATE = "20"
        FRONTEND_ORIGIN   = "https://${var.domain}"
      }
    }
    identity-service = {
      port    = 8081
      cpu     = 512
      memory  = 1024
      desired = 2
      secret_keys = [
        "DB_PASSWORD", "JOBRADAR_KEY_ENCRYPTION_SECRET", "JOBRADAR_ADMIN_EMAIL", "JOBRADAR_ADMIN_PASSWORD",
        "PROFILE_SERVICE_CLIENT_SECRET", "INGESTION_SERVICE_CLIENT_SECRET", "MATCHING_SERVICE_CLIENT_SECRET",
        "TAILORING_SERVICE_CLIENT_SECRET", "APPLICATION_SERVICE_CLIENT_SECRET", "NOTIFICATION_SERVICE_CLIENT_SECRET",
        "LLM_GATEWAY_CLIENT_SECRET", "AGENT_SERVICE_CLIENT_SECRET", "RANKER_SERVICE_CLIENT_SECRET",
      ]
    }
    profile-service = {
      port    = 8082
      cpu     = 512
      memory  = 1024
      desired = 1
      env     = { LLM_GATEWAY_URL = "http://llm-gateway:8088" }
    }
    ingestion-service = {
      port    = 8083
      cpu     = 512
      memory  = 1024
      desired = 1
      env     = { INGESTION_SCHEDULING_ENABLED = "true" }
    }
    matching-service = {
      port    = 8084
      cpu     = 1024
      memory  = 2048
      desired = 2
      env = {
        PROFILE_SERVICE_URL   = "http://profile-service:8082"
        INGESTION_SERVICE_URL = "http://ingestion-service:8083"
        LLM_GATEWAY_URL       = "http://llm-gateway:8088"
        RANKER_SERVICE_URL    = "http://ranker-service:8090"
      }
    }
    tailoring-service = {
      port      = 8085
      cpu       = 512
      memory    = 1024
      desired   = 1
      s3_bucket = "cv"
      env = {
        PROFILE_URL     = "http://profile-service:8082"
        INGESTION_URL   = "http://ingestion-service:8083"
        LLM_GATEWAY_URL = "http://llm-gateway:8088"
      }
    }
    application-service = {
      port        = 8086
      cpu         = 512
      memory      = 1024
      desired     = 1
      secret_keys = ["DB_PASSWORD", "SERVICE_CLIENT_SECRET", "JOBRADAR_TOKEN_ENCRYPTION_SECRET", "GOOGLE_CLIENT_ID", "GOOGLE_CLIENT_SECRET"]
      env = {
        GOOGLE_REDIRECT_URI = "https://${var.domain}/api/applications/gmail/callback"
        INGESTION_URL       = "http://ingestion-service:8083"
        TAILORING_URL       = "http://tailoring-service:8085"
        PROFILE_URL         = "http://profile-service:8082"
        SMTP_HOST           = "email-smtp.${var.region}.amazonaws.com"
        SMTP_PORT           = "587"
      }
    }
    notification-service = {
      port        = 8087
      cpu         = 512
      memory      = 1024
      desired     = 1
      secret_keys = ["DB_PASSWORD", "SERVICE_CLIENT_SECRET", "TELEGRAM_BOT_TOKEN", "VAPID_PUBLIC_KEY", "VAPID_PRIVATE_KEY"]
      env = {
        FRONTEND_URL = "https://${var.domain}"
        NTFY_URL     = "https://ntfy.sh"
        SMTP_HOST    = "email-smtp.${var.region}.amazonaws.com"
        SMTP_PORT    = "587"
      }
    }
    llm-gateway = {
      port    = 8088
      cpu     = 512
      memory  = 1024
      desired = 2
      # Provider keys are optional keys of the same secret; add the ones you use.
      secret_keys = ["DB_PASSWORD", "SERVICE_CLIENT_SECRET", "REDIS_PASSWORD", "NVIDIA_API_KEY", "GROQ_API_KEY", "GEMINI_API_KEY"]
      env         = { LLM_ALLOW_MOCK = "false" }
    }
    agent-service = {
      port    = 8089
      cpu     = 512
      memory  = 1024
      desired = 1
      env = {
        LLM_GATEWAY_URL = "http://llm-gateway:8088"
        PROFILE_URL     = "http://profile-service:8082"
        MATCHING_URL    = "http://matching-service:8084"
        INGESTION_URL   = "http://ingestion-service:8083"
        TAILORING_URL   = "http://tailoring-service:8085"
        APPLICATION_URL = "http://application-service:8086"
      }
    }
    ranker-service = {
      port        = 8090
      cpu         = 1024
      memory      = 2048
      desired     = 1
      database    = false
      spring_boot = false
      s3_bucket   = "models"
      health_path = "/readyz"
      secret_keys = ["DATABASE_URL", "SERVICE_CLIENT_SECRET"]
      env = {
        MATCHING_BASE_URL = "http://matching-service:8084"
        JWKS_URI          = "http://identity-service:8081/.well-known/jwks.json"
        SERVICE_TOKEN_URI = "http://identity-service:8081/oauth2/token"
        SERVICE_CLIENT_ID = "ranker-service"
      }
    }
    web = {
      port        = 8080
      cpu         = 256
      memory      = 512
      desired     = 2
      database    = false
      public      = true
      spring_boot = false
      health_path = "/healthz"
      secret_keys = []
      env         = { GATEWAY_URL = "http://gateway:8080" }
    }
  }
}
