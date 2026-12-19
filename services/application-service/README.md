# application-service

The application lifecycle as a state machine, from proposed to sent to interview or offer. Holds the review queue, enforces the daily cap and approval before any send, sends from the user's own Gmail and schedules follow-ups.

- **Port:** 8086 when run on its own (the gateway routes to it under `/api`).
- **Design:** [03 · Services](../../docs/v2/03-services.md#application-service). Code follows the
  `api` / `application` / `domain` / `infra` / `config` layout from the
  [engineering guide](../../docs/v2/15-engineering-guide.md), checked by an ArchUnit test.
- **Online:** it runs inside the one-process [`lite`](../lite/README.md) build.

```bash
./mvnw -pl services/application-service -am verify -Pfast      # unit and slice tests
./mvnw -pl services/application-service -am verify              # plus Testcontainers integration tests
./mvnw -pl services/application-service -am spring-boot:run     # run it (needs `make up-infra`)
```
