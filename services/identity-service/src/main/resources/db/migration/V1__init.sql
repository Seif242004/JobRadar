-- identity-service schema (docs/v2/04-data-model.md). Modulith creates event_publication itself.

create table app_user (
    id            uuid primary key,
    email         text        not null,
    password_hash text        not null,
    display_name  text        not null,
    created_at    timestamptz not null,
    last_login_at timestamptz,
    deleted_at    timestamptz,
    version       bigint      not null default 0,
    -- Emails are stored normalized, so a plain unique index is case-insensitive in effect.
    constraint app_user_email_lowercase check (email = lower(email))
);
create unique index app_user_email_key on app_user (email);
-- The nightly job replays recent deletions; only deleted rows are indexed.
create index app_user_deleted_at_idx on app_user (deleted_at) where deleted_at is not null;

create table app_user_role (
    user_id uuid not null references app_user (id) on delete cascade,
    role    text not null check (role in ('USER', 'ADMIN')),
    primary key (user_id, role)
);

create table invite (
    code       text primary key,
    created_by uuid        not null,
    email      text check (email = lower(email)),
    created_at timestamptz not null,
    expires_at timestamptz not null,
    used_at    timestamptz,
    used_by    uuid,
    version    bigint      not null default 0,
    constraint invite_used_consistently check ((used_at is null) = (used_by is null))
);
create index invite_listing_idx on invite (created_at desc, code desc);

create table refresh_token (
    id          uuid primary key,
    user_id     uuid        not null,
    family_id   uuid        not null,
    token_hash  text        not null,
    issued_at   timestamptz not null,
    expires_at  timestamptz not null,
    revoked_at  timestamptz,
    replaced_by uuid,
    version     bigint      not null default 0
);
create unique index refresh_token_hash_key on refresh_token (token_hash);
create index refresh_token_user_idx on refresh_token (user_id);
create index refresh_token_family_idx on refresh_token (family_id);
create index refresh_token_expires_idx on refresh_token (expires_at);

create table signing_key (
    kid             text primary key,
    algorithm       text        not null default 'RS256',
    public_jwk      text        not null,
    private_key_enc text        not null,
    status          text        not null check (status in ('ACTIVE', 'RETIRED')),
    created_at      timestamptz not null,
    retired_at      timestamptz,
    version         bigint      not null default 0,
    constraint signing_key_retired_consistently check ((status = 'RETIRED') = (retired_at is not null))
);
-- At most one key signs at any time, even with several identity instances rotating concurrently.
create unique index signing_key_one_active on signing_key (status) where status = 'ACTIVE';
