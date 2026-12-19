# JobRadar v2 design

JobRadar v2 rebuilds the v1 modular monolith as a set of Spring Boot microservices, a React web app
and an AI agent that can run on many LLM providers. This folder is the design. Every decision that
shaped it has an Architecture Decision Record (ADR) in [`adr/`](adr/README.md) with the reasoning and
the options that lost.

| # | Document | What it answers |
| --- | --- | --- |
| 01 | [Vision and scope](01-vision-and-scope.md) | Who it is for, what it must do, what it will never do |
| 02 | [Architecture](02-architecture.md) | The system at a glance: context, containers, tech stack |
| 03 | [Services](03-services.md) | Each service: responsibility, data it owns, APIs, events |
| 04 | [Data model](04-data-model.md) | Tables per service, ownership rules, migrations |
| 05 | [Events](05-events.md) | Kafka topics, event schemas, delivery guarantees |
| 06 | [API contracts](06-api-contracts.md) | Gateway routes, REST conventions, errors, versioning |
| 07 | [Flows](07-flows.md) | Sequence diagrams for the main journeys |
| 08 | [AI agent and LLM gateway](08-ai-agent.md) | Provider layer, routing, tools, prompts, evals, guardrails |
| 09 | [Frontend and wireframes](09-frontend-and-wireframes.md) | Screens, navigation, design system, wireframes |
| 10 | [Deployment](10-deployment.md) | Docker Compose, Kubernetes, Terraform, environments |
| 11 | [CI/CD](11-ci-cd.md) | Pipelines, quality gates, releases |
| 12 | [Observability and security](12-observability-and-security.md) | Traces, metrics, logs, auth, secrets, threat model |
| 13 | [Testing strategy](13-testing-strategy.md) | Test pyramid, contract tests, LLM evals |
| 14 | [Roadmap](14-roadmap.md) | Phases and what "done" means for each |
| 15 | [Engineering guide](15-engineering-guide.md) | How code is laid out, tested and committed |
| 16 | [Internal APIs](16-internal-apis.md) | Exact request and response shapes between services |
| 17 | [Raya benchmark](17-raya-benchmark.md) | The closest competitor, what was adopted and what JobRadar does differently |
| 18 | [Job sources](18-job-sources.md) | Where jobs come from, the rules each connector follows, risks and the free JSearch key |
| 19 | [Free Oracle deploy](19-oracle-free-deploy.md) | Put the app online on an Always Free VM, with automatic deploys and the rules that keep it free |
| 20 | [Heuristic evaluation](20-heuristic-evaluation.md) | Nielsen's 10 heuristics across every page, with severities, fixes and the regression checks |
| 21 | [Free split deploy](21-free-split-deploy.md) | Supabase database, one-process API on Render, hourly refresh on GitHub Actions, site on Pages; no card |
| ADR | [Decision records](adr/README.md) | The 15 decisions behind the design, with the options that lost |
| Research | [Product research](research/product-research.md) | What Egyptian and regional career products do, and what JobRadar borrowed |

## Reading order for an interview

1. [01](01-vision-and-scope.md) for the problem.
2. [02](02-architecture.md) for the picture.
3. [ADR 0001](adr/0001-microservices-over-modular-monolith.md), the most likely first question:
   "why microservices, when v1 was a modular monolith?"
4. [07](07-flows.md) for how a posting becomes a sent application.
5. [08](08-ai-agent.md) for the AI part.
6. [17](17-raya-benchmark.md) for "how is this different from products that already exist?"
