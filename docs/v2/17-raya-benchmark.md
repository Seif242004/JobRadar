# 17. Benchmark: Talk with Raya

"Talk with Raya" is the closest existing product to JobRadar: an Egyptian AI agent that applies to
jobs for its users. This document records what it offers, what JobRadar adopted and where that lives
in the design, and what JobRadar deliberately does differently. JobRadar keeps its own name,
branding and visual design; nothing here copies Raya's interface or text.

An earlier research pass ([`research/product-research.md`](research/product-research.md)) could not find the
product; it has since been identified by its site.

## What Raya is (its own claims)

Everything in this section is what Raya's public site says about itself
(<https://talkwithraya.com>, read December 2026). None of it has been measured by JobRadar.

- Builds a CV through a short question-and-answer conversation (about 10 minutes).
- Improves an existing CV, applying changes the user approves.
- Searches LinkedIn, Wuzzuf, Indeed, company career pages and social-media posts.
- Matches jobs to the user's goals, across several job types at once.
- Sends tailored CVs from the user's own email address.
- Filters fake, MLM and pay-to-interview postings.
- Offers auto-apply or review-first, lets the user skip jobs, and can be cancelled at any time.
- Markets that "80% get interviews within 20 days". This is a marketing claim with no published
  method; JobRadar does not repeat it as a fact and measures its own outcomes instead.

## Feature-by-feature comparison

| Capability | Raya (claimed) | JobRadar v2 | Where in the design |
| --- | --- | --- | --- |
| CV from a conversation | ~10-minute Q&A | Adopted: copilot CV-builder mode writes **draft** bullets from each answer; the user confirms each | [08](08-ai-agent.md#cv-builder-mode), [03 profile](03-services.md#profile-service), [07 §2](07-flows.md#2-onboarding-pdf-upload-to-confirmed-bullets) |
| Start from an existing CV | Improves the user's CV | Adopted: PDF upload parsed into draft bullets with the source line attached; PDF not stored | [03 profile](03-services.md#profile-service), [04](04-data-model.md#profile) |
| CV improvements | Changes the user approves | Adopted and made stricter: per-change diffs with machine-computed `NEW_SKILL`, `NEW_NUMBER`, `NEW_ENTITY` flags; accept or reject one by one | [03 profile](03-services.md#profile-service), [09 CV studio](09-frontend-and-wireframes.md#wireframes) |
| Sources | LinkedIn, Wuzzuf, Indeed, career pages, social posts | **Different:** official ATS boards, public job APIs, career pages within `robots.txt`, and the user's own alert emails; no scraping of job boards or social media | [03 ingestion](03-services.md#ingestion-service), [01 guardrails](01-vision-and-scope.md#guardrails-carried-over-from-v1-enforced-in-code) |
| Fake-job filtering | Filters fake, MLM, pay-to-interview | Adopted: trust score with readable flags (`PAY_TO_APPLY`, `MLM`, `CONTACT_ONLY_WHATSAPP_OR_TELEGRAM`, `UNREALISTIC_PAY`, …); `LOW_TRUST` is ineligible and the reason is shown | [03 ingestion](03-services.md#ingestion-service), [04](04-data-model.md#ingestion) |
| Several job types at once | Yes | Adopted: job tracks, each with its own roles, keywords and base CV; each match records its best track | [03 profile](03-services.md#profile-service), [16](16-internal-apis.md#profile-service-8082) |
| Tailored CV per job | Yes | Already in v1, kept: the model picks bullet IDs only; a validator rejects anything not in the profile; one page | [03 tailoring](03-services.md#tailoring-service) |
| Sending | From the user's own email | Adopted: from the user's own Gmail, after approval, with duplicate-send protection | [07 §4](07-flows.md#4-review-queue-approve-and-send-through-gmail), [12](12-observability-and-security.md#secrets-and-third-party-access) |
| Apply mode | Auto-apply or review-first | **Different:** review-first only, made fast: a review queue with one tap per item and bulk approve of ticked items | [03 application](03-services.md#application-service), [09 review queue](09-frontend-and-wireframes.md#wireframes) |
| Skip and cancel | Skip jobs, cancel anytime | Adopted: skip in one tap (also trains the ranker); account deletion erases everything | [07 §5](07-flows.md#5-feedback-to-ranker-training), [07 §7](07-flows.md#7-account-deletion-fan-out) |
| Onboarding | Guided | Adopted: a five-step wizard (tracks, CV, review drafts, channels, Gmail) | [09](09-frontend-and-wireframes.md#information-architecture-and-routes) |
| Outcome claims | "80% interviews in 20 days" (marketing) | **Different:** measured, per user: share of sent applications reaching interview within N days, by source, track and CV version | [03 application](03-services.md#application-service), [12 dashboards](12-observability-and-security.md#dashboards-deployobservabilitydashboards) |
| Freshness | Not stated | JobRadar's core: 1-minute ingestion ticks, hot band, push within 5 minutes of publication | [01 goals](01-vision-and-scope.md#goals), [07 §3](07-flows.md#3-posting-to-notification) |
| Explainable ranking | Not stated | Score blend and one-line reason on every match; learned ranker from the user's own feedback | [08 §3](08-ai-agent.md#3-learned-ranker) |
| Copilot questions | Chat with the agent | Tool-using copilot over the user's own data, propose-only tools | [08](08-ai-agent.md#2-the-agent) |
| Price | Commercial product | Free, invite-only, runs on free tiers | [10](10-deployment.md#free-tier-hosting-one-always-free-vm) |

## What JobRadar adopted

1. **Conversational CV builder.** Lowers the barrier for a friend with no CV file. The agent writes
   drafts only; the tool to confirm a bullet does not exist on the agent side.
2. **PDF upload parsed into drafts.** The fastest start for someone who has a CV; each draft keeps the
   line it came from, so the user can check it.
3. **Suggestion diffs with no-invention flags.** Raya asks for approval; JobRadar adds a deterministic
   check of what the rewrite introduced, because an approval of a fluent sentence can hide an
   invented figure.
4. **Scam and fake-posting trust scoring** in ingestion, explained to the user rather than silently
   dropped.
5. **Multiple job tracks with their own base CVs**, so "Backend" and "AI engineer" searches run side
   by side without one CV diluting the other.
6. **A one-tap review queue with bulk approve**, which gets most of auto-apply's speed while keeping
   the human decision.
7. **Sending from the user's own Gmail**, so replies land in the user's inbox and the recruiter sees a
   real person.
8. **An onboarding wizard** and **outcome analytics** (interviews within N days).

## What JobRadar does differently, and why

| Decision | Why |
| --- | --- |
| No auto-apply, ever | Applications go out in the user's name and cannot be recalled. A wrong send costs the user a first impression with a company they may only get one chance at. Guardrail 3 is enforced by the absence of any send capability outside the approval endpoint. |
| No scraping of LinkedIn, Wuzzuf, Indeed, Bayt or social media | Their terms forbid automated access and their `robots.txt` disallows it; a portfolio project that breaks terms of service is a liability, not a feature. Alert emails the user already receives carry that content legally. |
| Machine-checked "no invention" | Recruiters in Egypt's small tech scene compare notes; one inflated number discredits every CV. The validator makes "the CV only says what you wrote" a property, not a promise. |
| Freshness over volume | Early applications to a few fitting postings beat many late ones; JobRadar ranks by fit × freshness decay rather than maximising the number of applications. |
| Measured outcomes, no headline claim | The metric is computed from each user's own application history and shown with its denominator. |
| English CVs only | A v1 decision that still holds; the target roles (software, AI) hire in English. |
| Own name, branding and design | JobRadar is an independent project; the benchmark informs features, not identity. |

## Open questions

- Raya's actual sourcing method for LinkedIn and social posts is not public; this comparison takes no
  position on its compliance and only states JobRadar's own rule.
- If Raya publishes how its interview rate is measured, compare JobRadar's metric on the same
  definition.
