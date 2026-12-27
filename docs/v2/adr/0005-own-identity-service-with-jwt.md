# ADR 0005: Own identity service issuing JWTs

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

v2 is multi-user and invite-only. Every service must know who the caller is without calling a
central service per request, background jobs need their own credentials, and deletion must be
complete. The owner wants to understand token-based auth in depth, and nothing may cost money.

## Decision

A dedicated identity-service that:

- handles invite-only registration, login, logout and account deletion;
- issues **ES256 access tokens** (15 minutes) whose public keys are published at
  `/.well-known/jwks.json`; the gateway and every service validate locally;
- issues **opaque refresh tokens** stored hashed, rotated on every use, grouped in families with
  **reuse detection** (a replayed old token revokes the family);
- issues **client-credentials tokens** (`scope=internal`) for service-to-service calls;
- rotates signing keys every 90 days, keeping old public keys until their tokens expire.

The JWT handling uses Spring Security's resource server on the consuming side and Nimbus JOSE + JWT
for signing in identity ([12](../12-observability-and-security.md#authentication-and-tokens)).

## Consequences

- Stateless validation everywhere; identity being down blocks only login and refresh, not requests
  with a valid access token.
- Revocation of an access token is not instant by design; the 15-minute lifetime plus a Redis
  `revoked-user` check at the gateway (used on deletion) bounds it.
- Security-critical code is ours to get right: hashing, rotation, key storage. It is covered by
  focused unit tests and the threat model, and kept small.
- No social login in v2.0; Google sign-in can be added as another grant later.

## Changed December 2026: ES256 instead of RS256

Signing one token with a 2048-bit RSA key took 14 ms of CPU on the free deploy, and 0.5 ms with a P-256 key.
On a tenth of a CPU, where every app open signs a token, that was about half of the work. The hourly
maintenance job replaces an active RSA key by an EC one; both kinds stay accepted until the last RSA token
has expired. A server from before this change can't read the EC key: to go back to one, delete the `ACTIVE`
row in `identity.signing_key` first, and it makes itself a new RSA key.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Keycloak | Full-featured and standard, but ~1 GB of RAM on a free VM shared by 11 services, and it hides the mechanics the owner wants to learn. A good choice for a team product. |
| Spring Authorization Server | Strong option for full OAuth 2.1/OIDC; more than an invite-only first-party SPA needs. A natural migration path if third-party clients appear. |
| Hosted auth (Auth0, Cognito, Firebase) | Free tiers exist but add an external dependency, vendor lock-in and data residency questions. |
| Server sessions in Redis | Every service would need session lookups; does not fit independent services. |
| Long-lived JWTs without refresh | Cannot be revoked; theft lasts until expiry. |
