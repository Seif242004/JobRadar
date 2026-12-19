# profile-service

The user's master profile: search preferences, job tracks, CV bullets, base CVs and the company watchlist. Turns an uploaded PDF or a chat into draft bullets the user confirms, and flags any suggested rewrite that adds a skill, number or employer the user never wrote.

- **Port:** 8082 when run on its own (the gateway routes to it under `/api`).
- **Design:** [03 · Services](../../docs/v2/03-services.md#profile-service). Code follows the
  `api` / `application` / `domain` / `infra` / `config` layout from the
  [engineering guide](../../docs/v2/15-engineering-guide.md), checked by an ArchUnit test.
- **Online:** it runs inside the one-process [`lite`](../lite/README.md) build.

```bash
./mvnw -pl services/profile-service -am verify -Pfast      # unit and slice tests
./mvnw -pl services/profile-service -am verify              # plus Testcontainers integration tests
./mvnw -pl services/profile-service -am spring-boot:run     # run it (needs `make up-infra`)
```
