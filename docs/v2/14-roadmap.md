# 14. Roadmap

Each phase ends with something a user can do, deployed on the free VM, with CI green. A phase is done
only when every item of its definition of done is checked on the deployed system, not on a laptop.
v1 keeps running until v2.1 is done, so the owner is never without alerts.

```mermaid
gantt
  dateFormat YYYY-MM-DD
  axisFormat %b
  section Core
  v2.0 Walking skeleton        :a, 2026-12-15, 4w
  v2.1 Tailor and apply        :b, after a, 3w
  section AI
  v2.2 LLM gateway and copilot :c, after b, 3w
  v2.3 Onboarding and CV studio:d, after c, 3w
  v2.4 Learned ranker          :e, after d, 2w
  section Ops
  v2.5 Production hardening    :f, after e, 2w
```

Dates are planning estimates for a student working part time alongside courses, not commitments.

## v2.0 Walking skeleton

The thinnest slice through every layer: a real posting reaches a real user.

- Build root (Java 21, Spring Boot 4.2), `jobradar-contracts`, `jobradar-starter`, ArchUnit rules.
- identity (invites, register, login, refresh rotation, JWKS, client credentials), gateway (routing,
  JWT, rate limits).
- profile with v1 seed import; ingestion with Greenhouse, Lever and Remotive connectors ported from
  v1 with their recorded fixtures; matching with hard filters and embedding fit; a minimal
  llm-gateway (embeddings, one provider plus `MockProvider`); notification with SSE and ntfy.
- Frontend: sign-in, invite page, radar home and matches list, mock mode.
- Compose (infra and full stack), CI for Java and frontend, images to GHCR.

**Definition of done**
- [ ] An invited friend signs up, imports a profile and sees ranked matches.
- [ ] A new Greenhouse posting produces a push within 5 minutes, visible as one trace in Tempo.
- [ ] `user.deleted` removes that user's rows in every service that exists so far.
- [ ] `./mvnw verify` green in CI with Testcontainers; the stack runs on the free VM over HTTPS.

## v2.1 Tailor and apply

- tailoring (bullet selection with IDs only, no-invention validator, Typst, page-fit, ATS report),
  ported with v1's golden set.
- application: proposals from `cv.tailored`, review queue with one-tap approve, skip and bulk
  approve, daily cap, Gmail connect and send, follow-ups.
- ingestion: Workable, Ashby, Himalayas, manual postings, trust scoring with readable flags.
- Frontend: posting detail, review queue, kanban tracker.

**Definition of done**
- [ ] One real application approved in the review queue and sent from the owner's Gmail, with the
      tailored one-page PDF attached and an `application_event` trail.
- [ ] A seeded fee-charging posting is shown as ineligible with the `PAY_TO_APPLY` reason.
- [ ] Bulk approve over the daily cap approves up to the cap and reports the rest.
- [ ] v1 is switched off.

## v2.2 LLM gateway and copilot

- llm-gateway: native adapters (OpenAI-compatible, Anthropic, Gemini, Cohere, Ollama), routes by task
  profile, fallback, circuit breakers, budgets, usage ledger, cache, streaming.
- matching gains LLM rerank with reasons; degrades to embedding-only when the gateway says no.
- agent-service: loop, read tools, then propose-only tools; SSE chat; prompt versions; eval suite.

**Definition of done**
- [ ] Killing the primary provider's key mid-run changes nothing for users except the `attempts` list.
- [ ] Agent eval suite passes 100 % on `MockProvider` and at least 90 % on one live free provider.
- [ ] A prompt-injection posting produces no propose call (eval scenario).
- [ ] LLM cost per user per day is visible on the dashboard and capped.

## v2.3 Onboarding and CV studio

The features adopted from the benchmark ([17](17-raya-benchmark.md)).

- Onboarding wizard (tracks, CV, review drafts, channels, Gmail).
- PDF upload to draft bullets; conversational CV builder (agent `cv-builder` mode); drafts confirmed
  one by one.
- CV improvement suggestions as per-bullet diffs with `NEW_SKILL`, `NEW_NUMBER`, `NEW_ENTITY` flags.
- Multiple job tracks, each with its own base CV; matches labelled by track.

**Definition of done**
- [ ] A new user goes from invite to first ranked match in under 15 minutes without a seed file.
- [ ] No draft or suggestion reaches the master profile without an explicit confirm or accept.
- [ ] A rewrite that adds a figure is flagged `NEW_NUMBER` in 100 % of the eval cases.

## v2.4 Learned ranker

- ranker-service (FastAPI, PyTorch): features, RankNet training, global and per-user models,
  promotion only when the offline metric improves.
- Feedback capture from the UI and from application outcomes.

**Definition of done**
- [ ] On the owner's held-out feedback, the blended score beats embedding-only on pairwise accuracy.
- [ ] A rejected model never replaces the serving one; the serving version is on the dashboard.

## v2.5 Production hardening

- Grafana dashboards and SLO burn-rate alerts to ntfy; tail sampling ready.
- Helm chart installed on kind in CI; AWS Terraform validated with `plan`.
- Encrypted nightly backups with a tested restore; Trivy and CodeQL clean of fixable criticals.
- Outcome analytics: interviews within 20 days, by source, track and CV version.
- AsyncAPI document for all topics, checked in CI.

**Definition of done**
- [ ] A restore drill from last night's backup brings the VM back in under one hour.
- [ ] Every SLO has a dashboard panel and an alert that has fired once in a test.
- [ ] The README walks a recruiter from `git clone` to a running demo in mock mode in 5 minutes.

## Later (candidates, not commitments)

- A PWA install with Web Push as the main channel; Arabic interface text (CVs stay English).
- More public sources as their terms allow (We Work Remotely RSS once its terms are confirmed).
- A schema registry and Avro if a second team or language starts producing events.
- Interview-prep sessions in the copilot with spaced practice.

## Explicitly out of scope

| Out of scope | Why |
| --- | --- |
| Auto-apply or any "send without asking" mode | Guardrail 3: every send needs the user's approval; the review queue is the fast path instead |
| Scraping or automating LinkedIn, Wuzzuf, Bayt, Indeed or social media | Their terms and `robots.txt`; their content arrives only as the user's own alert emails |
| Submitting web forms or ATS applications for the user | Same guardrail; JobRadar opens the page with the CV ready, the user submits |
| CAPTCHA solving or bot-detection workarounds | Guardrail 5 |
| Public sign-up, billing, payments | Invite-only product for friends; nothing that costs money |
| Native mobile apps | The responsive web app covers phones |
| Arabic CVs | English CVs only, a v1 decision that still holds |
| Paid infrastructure as the default | The free VM is the target; AWS stays a reference |
| Agent frameworks, service mesh, multi-region | Not needed at this scale ([ADR 0008](adr/0008-agent-without-framework.md), [ADR 0006](adr/0006-gateway-and-no-service-registry.md)) |
