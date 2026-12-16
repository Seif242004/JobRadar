-- Usage ledger: one row per provider attempt (and per cache hit). Budgets sum today's rows.
create table usage_record (
    id            uuid primary key,
    user_id       uuid,                                  -- null for background calls without a user
    purpose       text           not null,               -- rerank, tailor, agent, email-draft ...
    provider      text           not null,
    model         text           not null,
    profile       text           not null,               -- fast, smart, ... or the pinned provider/model
    input_tokens  integer        not null default 0,
    output_tokens integer        not null default 0,
    cost_usd      numeric(12, 6) not null default 0,     -- from catalog prices at call time
    latency_ms    integer        not null default 0,
    outcome       text           not null check (outcome in ('ok', 'rate_limited', 'timeout', 'error', 'rejected')),
    cached        boolean        not null default false,
    created_at    timestamptz    not null
);

-- Today's spend (global) and a user's usage history.
create index usage_record_created_at on usage_record (created_at);
create index usage_record_user_created_at on usage_record (user_id, created_at) where user_id is not null;

-- Budget overrides; configuration supplies the defaults. A null cap keeps the configured default.
create table budget (
    scope       text           not null check (scope in ('GLOBAL', 'USER')),
    subject     text           not null,                 -- 'global', or the user id
    daily_usd   numeric(12, 6),
    daily_calls integer,
    updated_at  timestamptz    not null default now(),
    primary key (scope, subject)
);

-- Idempotent consumption of user.deleted.
create table processed_event (
    event_id     uuid primary key,
    processed_at timestamptz not null default now()
);
