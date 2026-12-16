# ADR 0008: An agent loop without a framework

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

The copilot needs tool calling, streaming, persistence of every step, strict guardrails (no tool may
act in the user's name without approval) and deterministic tests. v1's spec excluded agent
frameworks (LangChain, LangGraph, CrewAI).

## Decision

agent-service implements a plain loop ([08](../08-ai-agent.md#loop)): call llm-gateway with the
conversation and tool definitions; if the model asks for tools, validate arguments against JSON
Schema, check the user may use the tool, execute (independent calls in parallel on virtual threads),
append results as delimited data, and repeat up to `maxSteps = 8`; otherwise stream the answer. Tools
are Spring beans implementing one `Tool` interface. Every step is an `agent_step` row and a span.

## Consequences

- A few hundred lines of code that the owner fully understands and can debug from a trace.
- Guardrails are structural: the registry simply contains no send or approve tool.
- Evals with `MockProvider` scripts are deterministic because there is no hidden framework state.
- Features that frameworks provide (memory strategies, planners, graph orchestration) must be built
  if needed; so far a trimmed history and a step limit are enough.

## Alternatives considered

| Option | Why not |
| --- | --- |
| LangChain4j | Mature Java option; adds abstractions over our own gateway, which already handles providers. Tool calling through our gateway would bypass most of it. |
| Spring AI `ChatClient` with tools | Same reasoning; it is built around direct provider clients, which conflicts with [ADR 0007](0007-own-llm-gateway.md). |
| LangGraph / CrewAI (Python) | A second agent runtime in another language; multi-agent orchestration is not needed. |
| Model Context Protocol server for tools | Interesting for exposing JobRadar to external assistants later; not needed inside the system. |
