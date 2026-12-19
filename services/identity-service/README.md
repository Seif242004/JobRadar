# identity-service

Accounts and tokens: sign-up, sign-in, rotating refresh tokens with reuse detection, account deletion, RS256 signing keys published as JWKS, and client-credentials tokens for service-to-service calls.

- **Port:** 8081 when run on its own (the gateway routes to it under `/api`).
- **Design:** [03 · Services](../../docs/v2/03-services.md#identity-service). Code follows the
  `api` / `application` / `domain` / `infra` / `config` layout from the
  [engineering guide](../../docs/v2/15-engineering-guide.md), checked by an ArchUnit test.
- **Online:** it runs inside the one-process [`lite`](../lite/README.md) build.

```bash
./mvnw -pl services/identity-service -am verify -Pfast      # unit and slice tests
./mvnw -pl services/identity-service -am verify              # plus Testcontainers integration tests
./mvnw -pl services/identity-service -am spring-boot:run     # run it (needs `make up-infra`)
```
