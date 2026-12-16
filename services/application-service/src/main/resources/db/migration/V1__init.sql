-- application-service schema. Every table is keyed or indexed by user_id so that user.deleted is a
-- handful of deletes; child rows of an application go with it through on delete cascade.

create table application (
    id                uuid primary key,
    user_id           uuid        not null,
    posting_id        uuid        not null,
    cv_version_id     uuid,
    channel           text        not null,  -- EMAIL | WEB | GOOGLE_FORM | ATS | UNKNOWN
    target            text,                  -- the email address for EMAIL, the apply URL otherwise
    status            text        not null,
    proposed_by       text        not null,  -- USER | AGENT | SYSTEM
    cover_note        text,
    posting_title     text,                  -- snapshots, so lists need no call to ingestion-service
    company_name      text,
    posting_source    text,
    approved_at       timestamptz,
    sent_at           timestamptz,
    external_message_id text,                -- Gmail message id or SMTP Message-ID once SENT
    last_send_error   text,
    created_at        timestamptz not null,
    updated_at        timestamptz not null,
    version           bigint      not null default 0,
    constraint application_user_posting_unique unique (user_id, posting_id)
);

create index application_user_status_idx on application (user_id, status, id desc);
-- The daily cap counts today's approvals that send; this keeps that count an index range scan.
create index application_user_approved_idx on application (user_id, approved_at) where channel = 'EMAIL';

-- Append-only history: one row per transition, including the creation (from_status null).
create table application_event (
    id             uuid primary key,
    application_id uuid        not null references application (id) on delete cascade,
    user_id        uuid        not null,
    from_status    text,
    to_status      text        not null,
    actor          text        not null,  -- USER | SYSTEM
    note           text,
    occurred_at    timestamptz not null
);

create index application_event_app_idx on application_event (application_id, occurred_at);
create index application_event_user_idx on application_event (user_id, to_status);

create table follow_up (
    id             uuid primary key,
    application_id uuid        not null references application (id) on delete cascade,
    user_id        uuid        not null,
    due_at         timestamptz not null,
    status         text        not null,  -- SCHEDULED | DUE | DONE | CANCELLED
    created_at     timestamptz not null,
    updated_at     timestamptz not null
);

create index follow_up_scan_idx on follow_up (status, due_at);
create index follow_up_user_idx on follow_up (user_id, status);

-- The send ledger is the double-send guard: one row per application, claimed atomically before the
-- email goes out. Only a FAILED row (Gmail said no, nothing left the system) can be claimed again;
-- an UNCERTAIN one (timeout after the request was written) is never retried automatically.
create table application_send (
    application_id uuid primary key references application (id) on delete cascade,
    user_id        uuid        not null,
    state          text        not null,  -- IN_FLIGHT | SENT | FAILED | UNCERTAIN
    attempts       int         not null default 1,
    sender         text        not null,  -- gmail | smtp | log
    message_id     text,
    error          text,
    started_at     timestamptz not null,
    finished_at    timestamptz
);

create index application_send_state_idx on application_send (state, started_at);

-- One linked Gmail account per user. The refresh token is AES-GCM encrypted with a key that only
-- lives in the environment; the database alone cannot send mail.
create table gmail_link (
    user_id                 uuid primary key,
    encrypted_refresh_token text        not null,
    scope                   text        not null,
    linked_at               timestamptz not null,
    updated_at              timestamptz not null
);

-- Pending OAuth authorization requests: the state finds the user on the public callback, the PKCE
-- verifier (encrypted) proves the code exchange comes from the same flow. Single use, short-lived.
create table gmail_oauth_state (
    state                  text primary key,
    user_id                uuid        not null,
    encrypted_code_verifier text       not null,
    created_at             timestamptz not null,
    expires_at             timestamptz not null
);

create index gmail_oauth_state_user_idx on gmail_oauth_state (user_id);

-- CV versions announced by cv.tailored, so a user can only attach a CV that tailoring made for them.
create table cv_version_ref (
    cv_version_id uuid primary key,
    user_id       uuid        not null,
    posting_id    uuid        not null,
    ats_score     double precision,
    created_at    timestamptz not null
);

create index cv_version_ref_user_posting_idx on cv_version_ref (user_id, posting_id, created_at desc);

-- Idempotency-Key replays: the first response to a key is stored and returned for 24 hours.
create table idempotency_key (
    user_id         uuid        not null,
    idempotency_key text        not null,
    request_hash    text        not null,
    response_status int,
    response_body   text,
    created_at      timestamptz not null,
    primary key (user_id, idempotency_key)
);

create index idempotency_key_created_idx on idempotency_key (created_at);

create table processed_event (
    event_id     uuid primary key,
    processed_at timestamptz not null default now()
);
