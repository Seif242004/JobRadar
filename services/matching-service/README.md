# matching-service

Decides what each user should look at: hard eligibility filters, embedding similarity in pgvector, the learned ranker and an LLM rerank, blended into one fit score with a one-line reason, then a band and priority that favour fresh postings.

- **Port:** 8084 when run on its own (the gateway routes to it under `/api`).
- **Design:** [03 · Services](../../docs/v2/03-services.md#matching-service). Code follows the
  `api` / `application` / `domain` / `infra` / `config` layout from the
  [engineering guide](../../docs/v2/15-engineering-guide.md), checked by an ArchUnit test.
- **Online:** it runs inside the one-process [`lite`](../lite/README.md) build.

```bash
./mvnw -pl services/matching-service -am verify -Pfast      # unit and slice tests
./mvnw -pl services/matching-service -am verify              # plus Testcontainers integration tests
./mvnw -pl services/matching-service -am spring-boot:run     # run it (needs `make up-infra`)
```
