## What and why

<!-- One or two sentences: the problem and the change. Link the issue: Closes #123 -->

## How it was tested

<!-- Commands you ran and what you checked by hand, e.g. ./mvnw -pl services/matching-service verify -->

## Checklist

- [ ] Title is a conventional commit (`feat(matching): ...`, `fix(gateway): ...`)
- [ ] Tests cover the change (unit for rules, slice per controller, `*IT` for persistence and Kafka)
- [ ] `make test` passes locally (and `make lint` for frontend or ranker changes)
- [ ] Public contracts: OpenAPI, event records in `platform/jobradar-contracts` and docs/v2 updated together
- [ ] Flyway migrations are expand-only (no rename or drop the previous release still uses)
- [ ] New configuration is in `.env.example`, `deploy/compose/compose.yml` and the Helm values
- [ ] No secrets, tokens or personal data in code, tests, logs or fixtures
