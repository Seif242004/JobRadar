# llm-gateway

The only service that talks to LLM providers. Native adapters for OpenAI-compatible APIs, Anthropic, Gemini, Cohere and Ollama, routing by task, fallback chains, circuit breakers, daily budgets, a usage ledger and a deterministic mock provider so everything runs without keys.

- **Port:** 8088 when run on its own (the gateway routes to it under `/api`).
- **Design:** [03 · Services](../../docs/v2/03-services.md#llm-gateway). Code follows the
  `api` / `application` / `domain` / `infra` / `config` layout from the
  [engineering guide](../../docs/v2/15-engineering-guide.md), checked by an ArchUnit test.
- **Online:** it runs inside the one-process [`lite`](../lite/README.md) build.

```bash
./mvnw -pl services/llm-gateway -am verify -Pfast      # unit and slice tests
./mvnw -pl services/llm-gateway -am verify              # plus Testcontainers integration tests
./mvnw -pl services/llm-gateway -am spring-boot:run     # run it (needs `make up-infra`)
```
