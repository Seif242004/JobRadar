# Security policy

## Supported versions

| Version | Supported |
| --- | --- |
| `v2` branch (2.x, in development) | yes |
| `main` branch (v1 monolith) | security fixes only, until v2.0 is released |

## Reporting a vulnerability

Please **do not open a public issue** for a security problem.

Report it privately through GitHub: on the repository page, open **Security → Report a
vulnerability** (private vulnerability reporting). Include what you found, how to reproduce it, the
affected service or file, and the impact you expect. A proof of concept is welcome; please do not
access data that is not yours or degrade a running deployment.

What to expect:

- an acknowledgement within 5 working days;
- an assessment and a planned fix date within 14 days;
- credit in the release notes once a fix is published, if you want it.

## Scope

In scope: the code in this repository (services, frontend, ranker, Helm chart, Terraform, compose
files and workflows). Out of scope: third-party job sources and LLM providers, findings that need a
compromised host or a stolen session, and rate-limit or denial-of-service reports against the demo
deployment.

## How the project protects itself

- No secret lives in the repository: every secret comes from an environment variable with no default;
  `.env` is generated locally by `deploy/scripts/init-env.sh` and is git-ignored.
- JWTs are RS256 with rotating keys and short lifetimes; refresh tokens rotate and are single use;
  service-to-service calls use client-credentials tokens.
- Gmail OAuth tokens are encrypted at rest; nothing is ever sent in the user's name without
  an explicit approval.
- CodeQL, Trivy image scanning, Dependabot and GitHub secret scanning run on the repository.

See [observability and security](docs/v2/12-observability-and-security.md) for the threat model.
