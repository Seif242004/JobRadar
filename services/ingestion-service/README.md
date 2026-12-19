# ingestion-service

The posting catalog. Runs every job source connector (company ATS boards, Wuzzuf, Bayt, remote boards, Google for Jobs through JSearch, shared links) on its own schedule and rate limit, respects `robots.txt`, deduplicates postings and scores how trustworthy each one looks. Sources are seeded from `src/main/resources/application.yml`; see [18 · Where jobs come from](../../docs/v2/18-job-sources.md).

- **Port:** 8083 when run on its own (the gateway routes to it under `/api`).
- **Design:** [03 · Services](../../docs/v2/03-services.md#ingestion-service). Code follows the
  `api` / `application` / `domain` / `infra` / `config` layout from the
  [engineering guide](../../docs/v2/15-engineering-guide.md), checked by an ArchUnit test.
- **Online:** it runs inside the one-process [`lite`](../lite/README.md) build.

```bash
./mvnw -pl services/ingestion-service -am verify -Pfast      # unit and slice tests
./mvnw -pl services/ingestion-service -am verify              # plus Testcontainers integration tests
./mvnw -pl services/ingestion-service -am spring-boot:run     # run it (needs `make up-infra`)
```
