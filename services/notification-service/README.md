# notification-service

Tells the user: pushes for new strong matches (Web Push, Telegram, ntfy, email), warm batches, the daily digest and follow-up reminders, with quiet hours and a daily cap. Also serves the live event stream for the open web app.

- **Port:** 8087 when run on its own (the gateway routes to it under `/api`).
- **Design:** [03 · Services](../../docs/v2/03-services.md#notification-service). Code follows the
  `api` / `application` / `domain` / `infra` / `config` layout from the
  [engineering guide](../../docs/v2/15-engineering-guide.md), checked by an ArchUnit test.
- **Online:** it runs inside the one-process [`lite`](../lite/README.md) build.

```bash
./mvnw -pl services/notification-service -am verify -Pfast      # unit and slice tests
./mvnw -pl services/notification-service -am verify              # plus Testcontainers integration tests
./mvnw -pl services/notification-service -am spring-boot:run     # run it (needs `make up-infra`)
```
