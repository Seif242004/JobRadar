# agent-service

The copilot: a tool-using agent loop over the LLM gateway that searches matches, explains scores, tailors CVs and drafts emails on the user's behalf. Anything that would act in the user's name is propose-only.

- **Port:** 8089 when run on its own (the gateway routes to it under `/api`).
- **Design:** [03 · Services](../../docs/v2/03-services.md#agent-service). Code follows the
  `api` / `application` / `domain` / `infra` / `config` layout from the
  [engineering guide](../../docs/v2/15-engineering-guide.md), checked by an ArchUnit test.
- **Online:** it runs inside the one-process [`lite`](../lite/README.md) build.

```bash
./mvnw -pl services/agent-service -am verify -Pfast      # unit and slice tests
./mvnw -pl services/agent-service -am verify              # plus Testcontainers integration tests
./mvnw -pl services/agent-service -am spring-boot:run     # run it (needs `make up-infra`)
```
