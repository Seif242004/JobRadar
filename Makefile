# JobRadar v2 developer commands. `make help` lists them.
#
# Everything runs through Docker Compose with the single .env at the repository root; `make env`
# creates it from .env.example and generates every local secret, and every target that starts
# containers runs it first.

SHELL := /usr/bin/env bash
.SHELLFLAGS := -euo pipefail -c
.DEFAULT_GOAL := help

ENV_FILE ?= .env
TAG      ?= local
MVN      ?= ./mvnw -B -ntp
COMPOSE  := docker compose --env-file $(ENV_FILE) -f deploy/compose/compose.yml
COMPOSE_INFRA := docker compose --env-file $(ENV_FILE) -f deploy/compose/compose.infra.yml
COMPOSE_OBS   := $(COMPOSE) -f deploy/compose/compose.observability.yml

JAVA_SERVICES := gateway identity-service profile-service ingestion-service matching-service \
                 tailoring-service application-service notification-service llm-gateway agent-service
REGISTRY := ghcr.io/seif242004/jobradar
comma := ,

.PHONY: help env up up-infra up-obs down logs ps build build-java build-ranker build-web \
        test test-it lint fmt demo-seed clean

help: ## Show this help
	@awk 'BEGIN { FS = ":.*## " } /^[a-zA-Z_-]+:.*## / { printf "  \033[36m%-12s\033[0m %s\n", $$1, $$2 }' $(MAKEFILE_LIST)

env: ## Create .env from .env.example and generate local secrets (idempotent)
	@ENV_FILE=$(ENV_FILE) deploy/scripts/init-env.sh

# ---------------------------------------------------------------------------------------------
# Run
# ---------------------------------------------------------------------------------------------

up: env ## Start the whole system (images from `make build`, or TAG=<sha|version> from GHCR)
	@if ! docker image inspect $(REGISTRY)/gateway:$(TAG) >/dev/null 2>&1 && [[ "$(TAG)" == "local" ]]; then \
	  echo "No local images yet: running make build first"; $(MAKE) --no-print-directory build; fi
	TAG=$(TAG) $(COMPOSE) up -d --wait --wait-timeout 600
	@echo
	@echo "  Web app  http://localhost:$${WEB_PORT:-3000}     (mock LLM, zero API keys)"
	@echo "  Gateway  http://localhost:$${GATEWAY_PORT:-8080}"
	@echo "  Mailpit  http://localhost:$${MAILPIT_UI_PORT:-8025}"
	@echo "  Next:    make demo-seed"

up-infra: env ## Start only Postgres, Kafka, Redis, S3 and Mailpit (run services from the IDE)
	$(COMPOSE_INFRA) up -d --wait
	@echo "Infra up: Postgres :5432, Kafka localhost:9092, Redis :6379, S3 :8333, Mailpit http://localhost:8025"

up-obs: env ## Start the whole system plus Grafana, Prometheus, Tempo, Loki and the OTel Collector
	JOBRADAR_TRACING_EXPORT=true TAG=$(TAG) $(COMPOSE_OBS) up -d --wait --wait-timeout 600
	@echo "Grafana http://localhost:$${GRAFANA_PORT:-3001} (admin / GRAFANA_ADMIN_PASSWORD in .env)"

down: ## Stop every container (data volumes are kept)
	-$(COMPOSE_OBS) --profile edge --profile tools down --remove-orphans

logs: ## Follow logs (all, or one: make logs s=matching-service)
	$(COMPOSE_OBS) logs -f --tail=200 $(s)

ps: ## Show container status and health
	$(COMPOSE_OBS) ps

demo-seed: ## Log in as the admin, import the example profile, trigger a source run
	@ENV_FILE=$(ENV_FILE) deploy/scripts/demo-seed.sh

# ---------------------------------------------------------------------------------------------
# Build and test
# ---------------------------------------------------------------------------------------------

build: build-java build-ranker build-web ## Build every image locally (tag "local")

# Two steps: the shared platform jars are installed first, then Jib runs on the service modules
# only (it would otherwise try to containerize the platform libraries too).
# JIB_FROM=mirror.gcr.io/library/eclipse-temurin:21-jre avoids Docker Hub rate limits.
build-java: ## Jib images of the 10 Spring Boot services into the local Docker daemon
	$(MVN) -q -Pfast -DskipTests -pl platform/jobradar-contracts,platform/jobradar-starter -am install
	$(MVN) -Pfast -DskipTests -pl $(subst $(eval) ,$(comma),$(addprefix services/,$(JAVA_SERVICES))) \
	  package jib:dockerBuild -Djib.to.tags=$(TAG) $(if $(JIB_FROM),-Djib.from.image=$(JIB_FROM))

build-ranker: ## ranker-service image from its Dockerfile
	docker build -t $(REGISTRY)/ranker-service:$(TAG) services/ranker-service

build-web: ## web image (React build served by unprivileged nginx)
	docker build -t $(REGISTRY)/web:$(TAG) frontend

test: ## Unit, slice and architecture tests of every module, frontend and ranker (no Docker)
	$(MVN) -Pfast verify
	cd frontend && npm ci --no-audit --no-fund && npx vitest run
	cd services/ranker-service && pytest

test-it: ## Integration tests (*IT) with Testcontainers; needs Docker
	$(MVN) verify

lint: ## Static checks: frontend (ESLint, tsc, Prettier), ranker (ruff, mypy), chart, Terraform, compose
	cd frontend && npm run lint && npm run typecheck && npm run format:check
	cd services/ranker-service && ruff check . && ruff format --check . && mypy
	helm lint deploy/helm/jobradar --strict
	terraform fmt -recursive -check deploy/terraform
	$(COMPOSE_OBS) --profile edge --profile tools config -q

fmt: ## Format frontend, ranker and Terraform code in place
	cd frontend && npm run format
	cd services/ranker-service && ruff format . && ruff check --fix .
	terraform fmt -recursive deploy/terraform

clean: ## Stop everything AND delete its volumes (databases, Kafka, S3, metrics), plus build output
	-$(COMPOSE_OBS) --profile edge --profile tools down --volumes --remove-orphans
	$(MVN) -q clean
	rm -rf frontend/dist
