# ADR 0007: Own LLM gateway with native adapters

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

Four services need models (matching: embeddings and rerank; tailoring: bullet selection; profile:
PDF structuring; agent: tool calling). Goals: run on 15+ providers including free tiers and a local
model, switch automatically when one fails or is rate-limited, cap spend per user and globally,
record every token, and keep provider keys in one place. v1 had one OpenAI-compatible client and
already hit retired model IDs and free-tier limits.

## Decision

A dedicated **llm-gateway** service ([08](../08-ai-agent.md#1-llm-gateway)):

- provider-neutral request model; native adapters for five wire protocols (OpenAI Chat Completions,
  Anthropic Messages, Gemini, Cohere, Ollama) plus a deterministic `MockProvider`; plain HTTP with
  `RestClient`, no provider SDKs;
- routing by **task profile** (`fast`, `smart`, `cheap`, `local`, `embedding`) over ordered
  candidates, skipping disabled, broken (circuit open), incapable or over-budget ones;
- fallback on 429/5xx/timeouts, fail-fast on 400; every attempt in the usage ledger;
- per-user and global daily budgets; Redis cache for deterministic calls and embeddings;
- streaming for the agent; vectors normalised to 1024 dimensions for every caller.

## Consequences

- Provider freedom by configuration; a key-less laptop runs on Mock or Ollama.
- One place for cost control, metrics and secrets; callers never see a provider key.
- Adapters are ours to maintain when providers change their APIs; contract tests with recorded
  responses per adapter catch regressions.
- An extra network hop per LLM call (milliseconds, negligible against model latency).
- Feature lag: a new provider capability (for example a new tool-calling field) needs adapter work
  before callers can use it.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Spring AI in each service | Good abstraction, but each service would hold keys and budgets; cross-service routing, fallback and ledger would still need building. Spring AI could be used inside the gateway's adapters later. |
| LiteLLM proxy (Python) | Mature and covers many providers; a strong alternative. Rejected to keep budgets, ledger and routing in the Java domain with the same tests and tracing, and as a learning goal. |
| Hosted routers (OpenRouter) as the only provider | One more vendor, no local model, budgets outside our control; kept as one candidate instead. |
| Provider SDKs | Many dependencies with different HTTP stacks and release cycles for a small surface we use. |
