# jobradar-starter

Shared Spring Boot auto-configuration every Java service gets by depending on this module: JWT
resource-server security, RFC 9457 problem-detail errors, tracing, JSON event serialisation and the
transactional outbox defaults. Keeping these in one place means each service only holds its own
business code. See the [engineering guide](../../docs/v2/15-engineering-guide.md).
