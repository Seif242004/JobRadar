# ECS on Fargate: one service per JobRadar component, discovered by name through ECS Service
# Connect, so the internal URLs are the same as in compose and Kubernetes
# (http://identity-service:8081, ...). The ALB is the only public entry: /api/* to the gateway,
# everything else to the web app.

locals {
  shared_env = {
    KAFKA_BOOTSTRAP_SERVERS = local.kafka_bootstrap
    JWKS_URI                = "http://identity-service:8081/.well-known/jwks.json"
    JWT_ISSUER              = var.jwt_issuer
    SERVICE_TOKEN_URI       = "http://identity-service:8081/oauth2/token"
    SPRING_PROFILES_ACTIVE  = "prod"
    JOBRADAR_LOG_FORMAT     = "ecs"
    REDIS_HOST              = aws_elasticache_replication_group.this.primary_endpoint_address
    REDIS_PORT              = "6379"
    S3_REGION               = data.aws_region.current.region
    AWS_DEFAULT_REGION      = data.aws_region.current.region
  }

  # identity-service -> jobradar_identity, llm-gateway -> jobradar_llm_gateway
  database_name = { for k, _ in var.services : k => "jobradar_${replace(trimsuffix(k, "-service"), "-", "_")}" }

  service_env = {
    for k, s in var.services : k => merge(
      s.spring_boot ? local.shared_env : {},
      { PORT = tostring(s.port) },
      s.database && s.spring_boot ? {
        DB_URL  = "jdbc:postgresql://${aws_db_instance.this.address}:5432/${local.database_name[k]}?sslmode=require"
        DB_USER = local.database_name[k]
      } : {},
      s.s3_bucket == null ? {} : { S3_BUCKET = aws_s3_bucket.this[s.s3_bucket].bucket },
      s.env,
    )
  }
}

resource "aws_cloudwatch_log_group" "this" {
  for_each          = var.services
  name              = "/ecs/${var.name}/${each.key}"
  retention_in_days = var.log_retention_days
}

resource "aws_ecs_cluster" "this" {
  name = var.name

  setting {
    name  = "containerInsights"
    value = "enabled"
  }
}

resource "aws_service_discovery_http_namespace" "this" {
  name        = "${var.name}.internal"
  description = "Service Connect namespace of JobRadar"
}

# Secrets Manager entries, one per service, created EMPTY. Put the JSON value out of band:
#   aws secretsmanager put-secret-value --secret-id jobradar/profile-service \
#     --secret-string '{"DB_PASSWORD":"...","SERVICE_CLIENT_SECRET":"..."}'
resource "aws_secretsmanager_secret" "service" {
  for_each                = { for k, s in var.services : k => s if length(s.secret_keys) > 0 }
  name                    = "${var.name}/${each.key}"
  description             = "Secrets of ${each.key}: ${join(", ", each.value.secret_keys)}"
  recovery_window_in_days = 7
}

resource "aws_ecs_task_definition" "this" {
  for_each                 = var.services
  family                   = "${var.name}-${each.key}"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = each.value.cpu
  memory                   = each.value.memory
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = aws_iam_role.task[each.key].arn

  runtime_platform {
    operating_system_family = "LINUX"
    # Graviton is ~20% cheaper; the images are multi-arch (amd64 + arm64).
    cpu_architecture = "ARM64"
  }

  container_definitions = jsonencode([{
    name         = each.key
    image        = "${var.image_registry}/${each.key}:${var.image_tag}"
    essential    = true
    portMappings = [{ name = "http", containerPort = each.value.port, protocol = "tcp", appProtocol = "http" }]
    environment  = [for k, v in local.service_env[each.key] : { name = k, value = v }]
    secrets = [
      for key in each.value.secret_keys : {
        name      = key
        valueFrom = "${aws_secretsmanager_secret.service[each.key].arn}:${key}::"
      }
    ]
    readonlyRootFilesystem = false
    stopTimeout            = 30
    logConfiguration = {
      logDriver = "awslogs"
      options = {
        awslogs-group         = aws_cloudwatch_log_group.this[each.key].name
        awslogs-region        = data.aws_region.current.region
        awslogs-stream-prefix = "app"
      }
    }
  }])
}

resource "aws_ecs_service" "this" {
  for_each                           = var.services
  name                               = each.key
  cluster                            = aws_ecs_cluster.this.id
  task_definition                    = aws_ecs_task_definition.this[each.key].arn
  desired_count                      = each.value.desired
  launch_type                        = "FARGATE"
  deployment_minimum_healthy_percent = 100
  deployment_maximum_percent         = 200
  health_check_grace_period_seconds  = each.value.public ? 120 : null
  enable_execute_command             = false

  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }

  network_configuration {
    subnets          = aws_subnet.private[*].id
    security_groups  = [aws_security_group.tasks.id]
    assign_public_ip = false
  }

  service_connect_configuration {
    enabled   = true
    namespace = aws_service_discovery_http_namespace.this.arn

    service {
      port_name      = "http"
      discovery_name = each.key
      client_alias {
        port     = each.value.port
        dns_name = each.key
      }
    }
  }

  dynamic "load_balancer" {
    for_each = each.value.public ? [1] : []
    content {
      target_group_arn = aws_lb_target_group.public[each.key].arn
      container_name   = each.key
      container_port   = each.value.port
    }
  }

  depends_on = [aws_lb_listener.https]
}

# --- Load balancer ------------------------------------------------------------------------------

resource "aws_lb" "this" {
  name                       = "${var.name}-alb"
  load_balancer_type         = "application"
  subnets                    = aws_subnet.public[*].id
  security_groups            = [aws_security_group.alb.id]
  drop_invalid_header_fields = true
  # Server-sent events (copilot, live notifications) stay open for a long time.
  idle_timeout = 3600
}

resource "aws_lb_target_group" "public" {
  for_each    = { for k, s in var.services : k => s if s.public }
  name        = substr("${var.name}-${each.key}", 0, 32)
  port        = each.value.port
  protocol    = "HTTP"
  target_type = "ip"
  vpc_id      = aws_vpc.this.id

  deregistration_delay = 30

  health_check {
    path                = each.value.health_path
    matcher             = "200"
    interval            = 15
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }
}

resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.this.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type = "redirect"
    redirect {
      port        = "443"
      protocol    = "HTTPS"
      status_code = "HTTP_301"
    }
  }
}

resource "aws_lb_listener" "https" {
  load_balancer_arn = aws_lb.this.arn
  port              = 443
  protocol          = "HTTPS"
  ssl_policy        = "ELBSecurityPolicy-TLS13-1-2-2021-06"
  certificate_arn   = var.certificate_arn

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.public["web"].arn
  }
}

resource "aws_lb_listener_rule" "api" {
  listener_arn = aws_lb_listener.https.arn
  priority     = 10

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.public["gateway"].arn
  }

  condition {
    path_pattern {
      values = ["/api/*"]
    }
  }
}
