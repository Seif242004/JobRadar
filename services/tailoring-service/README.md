# tailoring-service

Builds a one-page CV for a strong match. The model only picks and orders bullets the user wrote; a validator rejects anything it cannot trace back to the profile, and an ATS keyword report scores the result.

- **Port:** 8085 when run on its own (the gateway routes to it under `/api`).
- **Design:** [03 · Services](../../docs/v2/03-services.md#tailoring-service). Code follows the
  `api` / `application` / `domain` / `infra` / `config` layout from the
  [engineering guide](../../docs/v2/15-engineering-guide.md), checked by an ArchUnit test.
- **Online:** it runs inside the one-process [`lite`](../lite/README.md) build.

```bash
./mvnw -pl services/tailoring-service -am verify -Pfast      # unit and slice tests
./mvnw -pl services/tailoring-service -am verify              # plus Testcontainers integration tests
./mvnw -pl services/tailoring-service -am spring-boot:run     # run it (needs `make up-infra`)
```
