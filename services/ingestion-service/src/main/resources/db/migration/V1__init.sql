-- ingestion-service schema. Spring Modulith creates its own event_publication (outbox) table.
-- This service publishes events but consumes none, so it has no processed_event table.

create table company (
    id              uuid        primary key,
    name            text        not null,
    normalized_name text        not null unique,
    ats_type        text,
    ats_board_token text,
    careers_url     text,
    created_at      timestamptz not null default now()
);

-- One row per polled board, search feed or mailbox. Configuration (application.yml) owns type,
-- config, enabled, schedule and rate limit; the columns after them are run state.
create table source (
    key                   text        primary key,  -- e.g. greenhouse:gitlab
    type                  text        not null,     -- connector type, e.g. greenhouse
    config                jsonb       not null default '{}'::jsonb,
    enabled               boolean     not null default true,
    schedule              text        not null,     -- ISO-8601 interval (PT1H) or Spring cron
    rate_limit_per_minute integer     not null default 30,
    last_run_at           timestamptz,
    blocked_until         timestamptz,              -- back-off after HTTP 429
    lease_until           timestamptz               -- held while a run is in progress (one run at a time)
);

create table source_run (
    id          uuid        primary key,
    source_key  text        not null references source (key) on delete cascade,
    started_at  timestamptz not null,
    finished_at timestamptz,
    status      text        not null,
    fetched     integer     not null default 0,
    created     integer     not null default 0,
    updated     integer     not null default 0,
    closed      integer     not null default 0,
    error       text
);
create index source_run_by_source on source_run (source_key, started_at desc, id desc);

create table posting (
    id            uuid             primary key,  -- UUIDv7
    source        text             not null,     -- connector type (greenhouse, gmail, manual...)
    source_key    text,                          -- the source row that last listed it; null for manual
    external_id   text             not null,
    company_id    uuid             references company (id),
    company_name  text,
    title         text             not null,
    location      text,
    remote_policy text             not null,
    level         text             not null,
    job_type      text             not null,
    description   text,
    apply_url     text,
    apply_channel text             not null,
    apply_email   text,
    source_url    text,                          -- the page the posting was found on, when not the apply URL
    content_hash  text             not null,     -- normalised company + title + location
    posted_at     timestamptz,
    first_seen_at timestamptz      not null,
    last_seen_at  timestamptz      not null,
    closed_at     timestamptz,
    close_reason  text,
    missed_runs   integer          not null default 0,  -- consecutive complete runs it was missing from
    deadline      timestamptz,
    trust_score   double precision not null,
    trust_flags   text[]           not null default '{}',
    submitted_by  uuid,                          -- user who added it by hand
    search        tsvector generated always as (
                      setweight(to_tsvector('simple', coalesce(title, '')), 'A')
                      || setweight(to_tsvector('simple', coalesce(company_name, '')), 'B')
                      || setweight(to_tsvector('simple', coalesce(location, '')), 'C')
                      || setweight(to_tsvector('simple', coalesce(description, '')), 'D')) stored,
    unique (source, external_id)
);
create index posting_search on posting using gin (search);
create index posting_apply_url on posting (apply_url);
create index posting_source_url on posting (source_url) where source_url is not null;
create index posting_content_hash on posting (content_hash, first_seen_at);
create index posting_feed on posting (first_seen_at desc, id desc);
create index posting_open_by_source on posting (source_key) where closed_at is null;
create index posting_open_deadline on posting (deadline) where closed_at is null and deadline is not null;

-- First answer to POST /postings/manual per user and Idempotency-Key (replayed for 24 hours).
create table manual_posting_request (
    user_id         uuid        not null,
    idempotency_key text        not null,
    request_hash    text        not null,
    posting_id      uuid        not null references posting (id) on delete cascade,
    response_status integer     not null,
    created_at      timestamptz not null,
    primary key (user_id, idempotency_key)
);
