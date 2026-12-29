# 08. AI agent and LLM gateway

Two services do AI: **llm-gateway** knows how to talk to models; **agent-service** knows what to ask
them. Matching, tailoring and profile call the gateway directly for their narrow tasks (embeddings,
rerank, bullet selection, structuring an uploaded PDF into draft bullets). Nothing else in the system
holds a provider key.

## 1. LLM gateway

### Provider layer

```java
public interface ChatProvider {
    String id();                                   // "openai", "anthropic", "gemini", ...
    ProviderCapabilities capabilities();           // tools, json mode, vision, streaming, embeddings
    ChatResponse chat(ChatRequest request);        // blocking (virtual threads)
    Stream<ChatChunk> stream(ChatRequest request); // token stream
}

public interface EmbeddingProvider {
    EmbeddingResponse embed(EmbeddingRequest request);
}
```

`ChatRequest` is a provider-neutral model: messages (system, user, assistant, tool), tool
definitions as JSON Schema, `responseFormat` (text or JSON schema), temperature, max tokens. Each
adapter translates it to its wire protocol and back, including tool calls.

| Wire protocol | Adapter | Providers served |
| --- | --- | --- |
| OpenAI Chat Completions | `OpenAiCompatibleProvider` | OpenAI, Azure OpenAI, Groq, Mistral, DeepSeek, xAI, Together, Fireworks, OpenRouter, Perplexity, Cerebras, NVIDIA NIM, vLLM, LM Studio |
| Anthropic Messages | `AnthropicProvider` | Anthropic Claude (also via OpenRouter) |
| Google Generative Language | `GeminiProvider` | Gemini |
| Cohere Chat v2 | `CohereProvider` | Cohere Command |
| Ollama native | `OllamaProvider` | Any local model (Llama, Qwen, Mistral, Phi) |
| Deterministic | `MockProvider` | Tests and offline demo |

Adding a provider that speaks one of these protocols is configuration only:

```yaml
jobradar.llm.providers:
  groq:
    protocol: openai
    base-url: https://api.groq.com/openai/v1
    api-key: ${GROQ_API_KEY:}
    models:
      - id: llama-3.3-70b-versatile
        capabilities: [chat, tools, json]
        price-in: 0.59        # USD per 1M tokens
        price-out: 0.79
        context: 128000
```

A provider with no key is registered but disabled, so the same config works on a laptop with only
Ollama and in production with five keys.

### Routing

Callers ask for a **task profile**, not a model: `fast`, `smart`, `cheap`, `local`, `embedding`, or a
pinned `provider/model`. Each profile is an ordered list of candidates:

```yaml
jobradar.llm.routes:
  smart:     [anthropic/claude-sonnet, openai/gpt-4.1, gemini/gemini-2.5-pro, nvidia/nemotron-lightning, nvidia/gpt-oss-120b]
  fast:      [groq/llama-3.3-70b-versatile, gemini/gemini-2.5-flash, nvidia/nemotron-lightning, ollama/qwen3]
  cheap:     [nvidia/nemotron-lightning, nvidia/gpt-oss-20b, ollama/qwen3]
  embedding: [nvidia/nemotron-embed, openai/text-embedding-3-small, ollama/nomic-embed-text]
```

The router walks the list and skips a candidate when the provider is disabled, its circuit breaker is
open, it lacks a capability the request needs (tools, JSON schema), or the request would exceed the
caller's budget. On a retryable failure (429, 5xx, timeout) it moves to the next candidate; on a
non-retryable one (400 bad request) it fails fast. Every attempt is recorded. A model its provider no
longer has (404 or 410) is left out for an hour and does not count against the breaker, so one retired
model never stops the provider's others.

With only an NVIDIA key, every text answer comes from `nvidia/nemotron-3.5-lightning-30b-a3b`, with its
thinking turned off: the answers pick from a list or word one line, and thinking would take the whole
time limit. Thinking that a model sends anyway is never read (`OpenAiCompatibleProvider`).

Vectors come from `nvidia/nemotron-3.5-embed-1b` at 1024 values. It follows `nemotron-3-embed-1b`, which
NVIDIA retired on 23 November 2026. After a change of embedding model the website's server embeds and
scores the open postings again, 32 a minute; on a copy with 1,560 postings and 3 people that read about
2.6 kB per posting from the database.

### What leaves for a provider

llm-gateway takes email addresses, phone numbers and LinkedIn, GitHub, GitLab and Behance links out of
every message and every text to embed (`ContactDetails`), so this holds for CV lines, postings and what
people type to the Copilot. No prompt is given the person's name; a cold email is signed after the model
wrote it. A name or street address typed inside a CV line still goes, and the consent text says so.

NVIDIA's free API is a trial service. Its terms (version of 19 September 2025) allow testing and
evaluation, not production, say that no personal information about an identifiable person may be
uploaded, and say that content may be used to improve NVIDIA's products. CV lines are about a person even
without a name. So before JobRadar is opened to other people with the AI switch, use a provider or plan
whose terms allow it.

### Budgets, metering and caching

- Usage ledger: one row per attempt with tokens, cost (from the catalog prices), latency, outcome.
- Budgets: a global daily USD cap and a per-user daily cap (calls and USD). When a budget is spent the
  router only considers free candidates (price 0, such as NVIDIA's free endpoints and local Ollama);
  when none is available it returns `429 budget-exhausted` and callers degrade (matching uses the
  embedding score alone, as in v1).
- Cache: deterministic requests (`temperature = 0`, no tools) are cached in Redis by a hash of the
  normalized request for 24 hours. Embeddings of identical text are cached for 30 days.

## 2. The agent

### Loop

The agent is a plain loop, not a framework ([ADR 0008](adr/0008-agent-without-framework.md)):

```
messages = [system prompt (versioned), conversation history (trimmed to budget), user message]
for step in 1..maxSteps (8):
    response = llm.chat(profile = "smart", messages, tools = toolRegistry.definitionsFor(user))
    if response has tool calls:
        for each call (independent calls run in parallel on virtual threads):
            check: tool exists, arguments validate against its JSON schema, user may call it
            result = tool.execute(args, ToolContext(user JWT, conversation, run))
            append tool result (truncated to a token budget) to messages
            stream a `tool_call` and a `tool_result` event to the UI
        continue
    else:
        stream final answer tokens; persist messages and the run; stop
if maxSteps reached: answer with what is known and say what is missing
```

Every step (LLM call or tool call) is an `agent_step` row with input, output, latency and error, so a
conversation can be replayed and debugged. The run is one trace in Tempo.

### Tools

| Tool | Calls | Effect |
| --- | --- | --- |
| `search_postings(query, filters)` | matching `/search/semantic` | read |
| `list_matches(band, limit)` | matching `/matches` | read |
| `explain_match(postingId)` | matching `/matches/{id}` + ingestion `/postings/{id}` | read |
| `get_profile()` | profile `/profiles/me` | read |
| `compare_base_cvs(postingId)` | tailoring `/ats/{postingId}` | read |
| `tailor_cv(postingId)` | tailoring `POST /cv-versions` | creates a CV version (reversible) |
| `draft_application_email(postingId)` | llm-gateway, bound by the validator | returns a draft only |
| `propose_application(postingId, cvVersionId)` | application `POST /applications` | **propose only**; the user approves in the UI |
| `application_stats()` | application `/applications/stats` | read |
| `interview_prep(postingId)` | llm-gateway with posting and profile context | read |
| `record_feedback(postingId, kind)` | matching feedback | changes ranking (reversible) |
| `save_bullet_drafts(drafts[])` | profile `POST /profiles/me/drafts` | **draft only**; the user confirms each bullet |
| `suggest_cv_improvements(bulletIds[])` | llm-gateway, then profile `POST /profiles/me/suggestions` | **suggestion only**; flags computed by profile-service; the user accepts or rejects each diff |

There is deliberately no `approve_application`, `send_email`, `confirm_bullet` or `accept_suggestion`
tool. Guardrail 3 and the no-invention rule are enforced by the absence of the capability, not by a
prompt.

### CV builder mode

A conversation started from onboarding uses the `cv-builder` system prompt: about ten short questions
(education, each role or project, what was built, with what, measurable results), one at a time.
After each answer the agent calls `save_bullet_drafts` with bullets written only from that answer and
the answer excerpt attached. The CV studio shows the drafts beside the chat; the user edits, confirms
or rejects each one. A figure or skill the user did not say is exactly what the `NEW_NUMBER` and
`NEW_SKILL` checks catch, so drafts get the same flags as suggestions.

### Cold e-mail drafts

"Draft a cold email" on a job opens a dialog that only drafts; JobRadar never sends it. The person can
first check the company's own site (`POST /api/postings/company-site`): ingestion-service reads the
page once through the same URL guard, robots.txt check, blocked-host list and rate limit as a pasted
job link, and returns the site's own description and the addresses it lists. Nothing is stored. The
draft is written from one of the person's one-page CVs, never the Main CV. With AI on,
`POST /api/cold-email` asks the model for a short e-mail (who they are, what they can give, the role
named exactly, CV attached, a short call welcome) and checks it: no link, no part-time, full-time or
hours, no "what opportunities do you have", nothing needy, the role named, and no skill or number the
CV does not state. A failed draft is sent back once with the problems; a second failure, or no AI key,
answers 503 and the web app writes the draft from its own template under the same rules. Copy and
"Open in mail app" hand the draft to the person's own mail app.

### Better wordings for a CV line

CV studio rates and fixes a CV with rules in the browser. For a weak line the person can also press
"Reword with AI", which says beside it that this line and the title above it go to the model. It is never
offered for the Main CV. `POST /api/cv-line` returns up to three wordings and
throws out any that adds a number, skill, name or result, or a bigger part in the work, that the line
does not have. After two failed tries, or with no AI key, it answers 503 and the rules' own suggestion
stays.

### Asking before a CV goes to a model

No line of a CV goes to a model by itself until its owner says so. `aiConsent` in the preferences
(`preferences.ai_consent_at`, null until they agree) is off for every account, and four places check it:

| Where | With a yes | Without |
|---|---|---|
| Matching, closeness to the CV | each confirmed line is embedded once, and again when it changes | `WordFit` compares by shared words, in the service |
| Matching, AI read of a posting | the nearest lines go with the posting | left out of the score |
| Automatic and on-demand tailoring | all confirmed lines, to choose from | the built-in selector |
| Copilot tools that show the CV | name, city, education and lines | the tool says the CV is not shared |

"Fit with AI", "Write with AI" and "Reword with AI" say what they send and run only once pressed ("Fit with AI" is then remembered on the device until it is turned off). Taking the word back stops
new sending; earlier tool answers that hold the CV are left out of later messages.

### Prompts

Prompts are versioned resource files (`prompts/agent-system.v3.st`) rendered with a small template
engine; the version used is stored on every `agent_run`. The system prompt states the guardrails, the
current date and timezone (Africa/Cairo), the user's preferences summary, and the rule that every
claim about a posting must come from a tool result. Task prompts (rerank, bullet selection, email
draft, interview prep) live next to the service that uses them and return JSON validated against a
schema; a response that fails validation is retried once with the error appended, then the caller
degrades.

### Guardrails in code

| Risk | Control |
| --- | --- |
| Acting in the user's name | No send/approve tools; propose-only tools create records that need a UI approval |
| Invented CV content | Tailoring and email drafting pass through the no-invention validator (bullet IDs and a known-entity list) |
| Prompt injection from posting text | Tool results are wrapped as data with a delimiter and an instruction that their content is not instructions; tool calls are limited to the user's own resources by the JWT, so an injected "email this to X" has no tool to use |
| Cross-user leakage | Tools call services with the user's own JWT; services scope by JWT subject |
| Runaway cost | `maxSteps`, per-run token budget, per-user daily budget in the gateway |
| Hallucinated facts | System prompt requires citing tool results; postings are linked by ID in the answer and rendered as cards |

### Evaluation

`services/agent-service/src/test/resources/evals/*.yaml` holds scenarios: a user message, a fixture
world (profile, postings, matches) served by WireMock, and assertions on tool calls (which tools,
which arguments) and on the final answer (must mention, must not mention, cites posting IDs). The eval
suite runs against `MockProvider` scripts in CI (deterministic), and against a real provider on demand
(`./mvnw -Pevals -Djobradar.evals.provider=groq`), reporting pass rate, steps, tokens and cost per
scenario.

## 3. Learned ranker

Features per (user, posting): embedding fit, best-bullet similarity, title-role match, level match,
city/remote match, company on watchlist, source quality prior, posting age, description length, LLM
fit when present. Model: a two-layer MLP producing a score; trained with a pairwise logistic loss
(RankNet) on pairs where the user applied to one posting and skipped another shown in the same day.
Until a user has 30 feedback events, the global model (all users) is used. The final fit blends
embedding, ranker and LLM scores with weights in config, and the blend is visible in the match
explanation, so the user always sees why a score is what it is.
