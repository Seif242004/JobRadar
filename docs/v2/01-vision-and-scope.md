# 01. Vision and scope

## Problem

Junior engineers in Egypt look for work across Wuzzuf, Bayt, LinkedIn, company careers pages and
remote boards. Postings are scattered, many say "Egypt" but mean "relocate to Riyadh", and a posting
older than a day has usually been flooded with applications already. The hard part is not finding
*a* posting. It is finding the few fresh ones that fit, early, and sending a CV that matches them,
without spamming recruiters.

## Vision

JobRadar is an Egypt-first job-search copilot. It watches public sources continuously, ranks every
new posting against the user's own CV, tells the user what to apply to *now*, prepares a matching CV
from what the user already wrote, and answers questions through an AI agent: "which of today's
postings fit my backend skills?", "why is this one a 62?", "prepare me for the Instabug interview".

## Users

| Persona | Need |
| --- | --- |
| **Seif, the owner** | Fresh Egyptian and remote-from-Egypt postings for backend, AI and full-stack roles, ranked against his CV, with an alert within minutes for a strong match |
| **A friend he invites** | The same, with their own CV and preferences, without seeing anyone else's data |
| **A recruiter reading the repo** | A clear, defensible system: why each service exists, how it is tested, how it ships |

## Goals

1. **Freshness first.** A strong match posted in the last two hours reaches the user within five
   minutes of the source publishing it.
2. **Ranking the user trusts.** Every score comes with a reason the user can read, and the ranking
   learns from what the user applies to and skips.
3. **No invented content.** A tailored CV only selects and orders what the user wrote. A validator
   rejects anything else.
4. **Human in the loop.** Nothing leaves the system in the user's name without an explicit approval.
5. **Multi-user from day one.** Invite-only, per-user data isolation, one-click delete.
6. **Provider freedom.** The AI features run on any of 15+ LLM providers, including free tiers and a
   local model, chosen by configuration and switched automatically when one fails.
7. **Production habits on a student budget.** Infrastructure as code, CI/CD, tracing, dashboards,
   and a deployment that fits a free tier.

## Benchmark

The closest product is "Talk with Raya", an Egyptian agent that applies to jobs for its users.
JobRadar adopts its best ideas (conversational CV builder, PDF import, suggestion diffs, scam
filtering, job tracks, a review queue, sending from the user's own Gmail, outcome analytics) and
keeps its own guardrails: no auto-apply, no scraping of job boards or social media. See
[17-raya-benchmark.md](17-raya-benchmark.md).

## Non-goals

- Public sign-up, billing, a mobile app.
- Arabic CV variants (a decision from v1 that still holds).
- Auto-submitting forms or "easy apply" bots.

## Guardrails (carried over from v1, enforced in code)

1. **No scraping or automation of LinkedIn, Wuzzuf, Bayt, Indeed or social media.** Their content
   only arrives through alert emails the user receives in their own mailbox.
2. Official or public feeds only. Each source's terms, rate limits and `robots.txt` are respected.
3. Nothing is submitted without an explicit approval event. The AI agent cannot apply. It can only
   propose an application that the user approves in the UI.
4. No invented content in CVs or emails. The agent's drafting tools are bound by the same validator.
5. No CAPTCHA solving or bot-detection workarounds.
6. Narrow Gmail scopes, one label, tokens in a secrets store.
7. A daily cap on applications per user.

## What changes from v1

| Area | v1 | v2 |
| --- | --- | --- |
| Shape | Modular monolith (Java 25, Spring Boot 4.1, Spring Modulith), 3 deployables | 9 Spring Boot services behind a Spring Cloud Gateway, a Python ranker ([ADR 0001](adr/0001-microservices-over-modular-monolith.md)) |
| Messaging | SQS queues | Kafka topics with a transactional outbox |
| Users | Single user, local dashboard | Invite-only multi-user with JWT auth |
| AI | One OpenAI-compatible client, rerank and tailoring | LLM gateway with native adapters for many providers, routing, fallback, budgets, plus a tool-using agent |
| Ranking | Embedding similarity plus LLM rerank | Same, plus a learned ranker (PyTorch) trained on the user's own feedback |
| Frontend | One-page React dashboard | Full React app: radar, matches, CV studio, tracker, agent chat |
| Deploy | ECS Fargate (Terraform) | Docker Compose locally, Helm chart for Kubernetes, Terraform for a free-tier VM and for AWS |
| Observability | Logs | OpenTelemetry traces, Prometheus metrics, Grafana dashboards, structured logs |

v1's domain logic (source connectors, alert parsers, eligibility filters, bands, the no-invention
validator) was the valuable part and is ported into the new services with its tests.
