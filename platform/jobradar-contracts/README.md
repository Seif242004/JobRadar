# jobradar-contracts

The published language between services: event records (`posting.ingested`, `match.scored`,
`cv.tailored`, ...), topic names and shared enums such as the match band. Every service depends on
this module, so a change here is a change to the system's contracts; keep it additive or version the
event. See [05 · Events](../../docs/v2/05-events.md).
