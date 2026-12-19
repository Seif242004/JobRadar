# gateway

The single public entry point. Routes `/api/<service>/**` to each service, checks the JWT, rate-limits per user, sets CORS for the web app and adds a request id. It stores no data.

- **Port:** 8080 when run on its own (the gateway routes to it under `/api`).
- **Design:** [03 · Services](../../docs/v2/03-services.md#gateway). Code follows the
  `api` / `application` / `domain` / `infra` / `config` layout from the
  [engineering guide](../../docs/v2/15-engineering-guide.md), checked by an ArchUnit test.
- **Online:** it runs inside the one-process [`lite`](../lite/README.md) build.

```bash
./mvnw -pl services/gateway -am verify -Pfast      # unit and slice tests
./mvnw -pl services/gateway -am verify              # plus Testcontainers integration tests
./mvnw -pl services/gateway -am spring-boot:run     # run it (needs `make up-infra`)
```
