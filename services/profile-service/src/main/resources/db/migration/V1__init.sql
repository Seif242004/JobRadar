-- profile-service schema. Every user-owned table references profile(user_id) with on delete cascade,
-- so erasing a user (user.deleted) is a single delete of the profile row.

create table profile (
    user_id    uuid primary key,
    created_at timestamptz not null,
    updated_at timestamptz not null
);

-- Empty arrays mean "no restriction" for matching; the numeric defaults are the product defaults.
create table preferences (
    user_id                 uuid primary key references profile (user_id) on delete cascade,
    roles                   text[]      not null default '{}',
    levels                  text[]      not null default '{}',
    cities                  text[]      not null default '{}',
    remote_policies         text[]      not null default '{}',
    job_types               text[]      not null default '{}',
    max_posting_age_days    int         not null default 21 check (max_posting_age_days between 1 and 365),
    exclude_keywords        text[]      not null default '{}',
    timezone                text        not null default 'Africa/Cairo',
    daily_application_cap   int         not null default 10 check (daily_application_cap between 1 and 100),
    onboarding_completed_at timestamptz,
    updated_at              timestamptz not null,
    version                 bigint      not null default 0
);

create table cv_header (
    user_id    uuid primary key references profile (user_id) on delete cascade,
    full_name  text,
    headline   text,
    email      text,
    phone      text,
    location   text,
    links      jsonb       not null default '[]',   -- [{label, url}]
    education  jsonb       not null default '[]',   -- [{school, degree, start, end, details}]
    languages  text[]      not null default '{}',
    group_details jsonb    not null default '[]',   -- [{name, dates, subtitle}] print details per bullet group
    updated_at timestamptz not null,
    version    bigint      not null default 0
);

create table bullet (
    id         uuid primary key,                    -- UUIDv7, stable: tailored CVs reference it
    user_id    uuid        not null references profile (user_id) on delete cascade,
    section    text        not null check (section in ('EXPERIENCE', 'PROJECT', 'EDUCATION', 'SKILL', 'AWARD', 'OTHER')),
    group_name text,
    text       text        not null,
    tags       text[]      not null default '{}',
    skills     text[]      not null default '{}',
    metrics    text[]      not null default '{}',
    priority   int         not null default 3 check (priority between 1 and 5),
    position   int         not null default 0,
    status     text        not null check (status in ('DRAFT', 'ACTIVE', 'ARCHIVED')),
    source     text        not null check (source in ('MANUAL', 'SEED_IMPORT', 'PDF_IMPORT', 'AGENT')),
    created_at timestamptz not null,
    updated_at timestamptz not null,
    version    bigint      not null default 0
);
create index bullet_user_status_idx on bullet (user_id, status, section, position);
create index bullet_user_section_text_idx on bullet (user_id, section, md5(text));

create table base_cv (
    id         uuid primary key,
    user_id    uuid        not null references profile (user_id) on delete cascade,
    name       text        not null,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    version    bigint      not null default 0
);
create unique index base_cv_user_name_uq on base_cv (user_id, lower(name));

create table base_cv_bullet (
    base_cv_id uuid not null references base_cv (id) on delete cascade,
    bullet_id  uuid not null references bullet (id) on delete cascade,
    position   int  not null,
    primary key (base_cv_id, bullet_id)
);
create index base_cv_bullet_bullet_idx on base_cv_bullet (bullet_id);

create table track (
    id         uuid primary key,
    user_id    uuid        not null references profile (user_id) on delete cascade,
    name       text        not null,
    roles      text[]      not null default '{}',
    keywords   text[]      not null default '{}',
    base_cv_id uuid references base_cv (id) on delete set null,
    active     boolean     not null default true,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    version    bigint      not null default 0
);
create unique index track_user_name_uq on track (user_id, lower(name));

create table watchlist_entry (
    id           uuid primary key,
    user_id      uuid        not null references profile (user_id) on delete cascade,
    company_name text        not null,
    careers_url  text,
    notes        text,
    created_at   timestamptz not null,
    updated_at   timestamptz not null,
    version      bigint      not null default 0
);
create unique index watchlist_user_company_uq on watchlist_entry (user_id, lower(company_name));

-- An agent's proposed rewrite (bullet_id set) or new bullet (bullet_id null, section required).
create table bullet_suggestion (
    id            uuid primary key,
    user_id       uuid        not null references profile (user_id) on delete cascade,
    bullet_id     uuid references bullet (id) on delete cascade,
    section       text check (section in ('EXPERIENCE', 'PROJECT', 'EDUCATION', 'SKILL', 'AWARD', 'OTHER')),
    group_name    text,
    original_text text,                             -- snapshot for the diff and the staleness check
    proposed_text text        not null,
    rationale     text,
    flags         text[]      not null default '{}', -- NEW_SKILL, NEW_NUMBER, LONGER_THAN_LIMIT
    flag_details  text[]      not null default '{}', -- e.g. 'NEW_SKILL: Kubernetes'
    status        text        not null check (status in ('PENDING', 'ACCEPTED', 'REJECTED')),
    created_by    text        not null check (created_by in ('AGENT', 'SYSTEM')),
    created_at    timestamptz not null,
    decided_at    timestamptz,
    version       bigint      not null default 0,
    check (bullet_id is not null or section is not null)
);
create index bullet_suggestion_user_idx on bullet_suggestion (user_id, status, created_at desc);

-- Idempotency of imports: the same payload (by content hash) is applied once per user.
create table profile_import (
    user_id      uuid        not null references profile (user_id) on delete cascade,
    content_hash text        not null,
    kind         text        not null,
    imported_at  timestamptz not null,
    primary key (user_id, content_hash)
);

-- Idempotency of Kafka consumers (IdempotentConsumer from the starter).
create table processed_event (
    event_id     uuid primary key,
    processed_at timestamptz not null default now()
);
