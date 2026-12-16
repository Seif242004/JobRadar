-- tailoring-service schema (docs/v2/04-data-model.md, tailoring).

-- One tailored CV for one posting. Its text is never stored: the CV is the list of the user's own
-- bullet IDs (in rank order) plus the header, so the row can always be traced back to the profile.
create table cv_version (
    id                uuid primary key,              -- UUIDv7: time-ordered, the list cursor
    user_id           uuid        not null,
    posting_id        uuid        not null,
    base_cv_id        uuid,                          -- the base CV it started from, if any
    bullet_ids        uuid[]      not null default '{}',
    headline          text,                          -- one of the user's own headline lines
    ats_score         real,
    matched_keywords  text[]      not null default '{}',
    missing_keywords  text[]      not null default '{}',
    pdf_key           text,                          -- cv/<userId>/<id>.pdf, set when READY
    page_count        integer,
    renderer          text,                          -- typst or pdfbox
    status            text        not null check (status in ('PENDING', 'READY', 'FAILED')),
    error             text,
    selection_method  text check (selection_method in ('LLM', 'FALLBACK')),
    model             text,                          -- the LLM that chose the bullets, if one did
    validator_report  jsonb,                         -- why the fallback ran, dropped bullets, ATS details
    trigger           text        not null check (trigger in ('AUTO', 'ON_DEMAND')),
    posting_title     text,                          -- shown in lists without asking ingestion
    company_name      text,
    created_at        timestamptz not null,
    updated_at        timestamptz not null
);

-- "Does this user already have a CV for this posting?" and the per-posting list, newest first.
create index cv_version_user_posting on cv_version (user_id, posting_id, id desc);
-- The user's whole list, newest first.
create index cv_version_user on cv_version (user_id, id desc);

-- ATS scores of the user's base CVs, unchanged, for one posting (GET /ats/{postingId}).
create table ats_report (
    user_id     uuid        not null,
    posting_id  uuid        not null,
    base_cv_id  uuid        not null,
    name        text        not null,
    score       real        not null,
    matched     text[]      not null default '{}',
    missing     text[]      not null default '{}',
    created_at  timestamptz not null,
    primary key (user_id, posting_id, base_cv_id)
);

create index ats_report_user on ats_report (user_id);

-- Idempotency-Key of POST /cv-versions: a replay within 24 hours returns the first version.
create table tailor_request (
    user_id          uuid        not null,
    idempotency_key  text        not null,
    request_hash     text        not null,          -- a key reused for another request is rejected
    cv_version_id    uuid        not null,
    created_at       timestamptz not null,
    primary key (user_id, idempotency_key)
);

-- Kafka consumer idempotency (docs/v2/15-engineering-guide.md).
create table processed_event (
    event_id      uuid primary key,
    processed_at  timestamptz not null default now()
);
