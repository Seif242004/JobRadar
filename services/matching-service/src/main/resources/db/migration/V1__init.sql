-- matching-service schema (docs/v2/04-data-model.md, matching).
-- Every vector column is vector(1024): llm-gateway always returns exactly 1024 floats, L2-normalised.

create extension if not exists vector;

-- One row per posting in the catalog, with the fields the hard filters and the band rules need.
-- The description is a truncated copy (what is embedded and shown to the reranker), kept so that a
-- profile change can re-score hundreds of postings without fanning out to ingestion-service.
create table posting_embedding (
    posting_id         uuid primary key,
    embedding          vector(1024),            -- null until llm-gateway could embed it
    embedding_model    text,
    content_hash       text        not null,    -- of the embedded text; unchanged text is not re-embedded
    title              text        not null,
    company_name       text,
    location           text,
    remote_policy      text,
    level              text,
    job_type           text,
    description        text,
    description_length integer     not null default 0,
    source             text,
    trust_score        real,
    deadline           timestamptz,
    posted_at          timestamptz,
    first_seen_at      timestamptz not null,
    closed_at          timestamptz,
    embedded_at        timestamptz,
    updated_at         timestamptz not null
);

-- Approximate nearest neighbours for semantic search over the whole catalog.
create index posting_embedding_hnsw on posting_embedding using hnsw (embedding vector_cosine_ops);
create index posting_embedding_open on posting_embedding (first_seen_at desc) where closed_at is null;

-- One row per CV bullet. Bullets are few per user, so the nearest-bullet query is an exact scan over
-- the user's rows (by the user_id index); an HNSW index here would only make the filter worse.
create table bullet_embedding (
    bullet_id       uuid primary key,
    user_id         uuid        not null,
    text            text        not null,
    text_hash       text        not null,
    embedding       vector(1024),               -- null until embedded; filled lazily when the gateway was down
    embedding_model text,
    updated_at      timestamptz not null
);

create index bullet_embedding_user on bullet_embedding (user_id);

-- Projection of profile-service for the users matching scores postings for.
create table user_matching_profile (
    user_id     uuid primary key,
    preferences jsonb       not null,
    tracks      jsonb       not null default '[]'::jsonb,
    watchlist   jsonb       not null default '[]'::jsonb,
    updated_at  timestamptz not null
);

-- The verdict for one (user, posting). Band and priority are NOT stored: they depend on the clock and
-- are computed when read. rank_key is a time-invariant sort key with the same order as priority.
create table match (
    user_id           uuid             not null,
    posting_id        uuid             not null,
    eligible          boolean          not null,
    ineligible_reason text,
    embedding_fit     real,
    ranker_score      real,
    llm_fit           real,
    llm_reason        text,
    fit_score         real,
    features          jsonb            not null default '{}'::jsonb,
    explanation       jsonb            not null default '{}'::jsonb,
    track_id          uuid,
    best_bullet_ids   uuid[]           not null default '{}',
    rank_key          double precision not null,
    scored_band       text             not null,   -- band at scoring time, for "new hot today"
    scored_at         timestamptz      not null,
    model_version     text,
    last_feedback     text,
    primary key (user_id, posting_id)
);

create index match_user_rank on match (user_id, rank_key desc, posting_id desc) where eligible;
create index match_posting on match (posting_id);

create table feedback (
    id         uuid primary key,
    user_id    uuid        not null,
    posting_id uuid        not null,
    kind       text        not null,
    fit_score  real,
    features   jsonb       not null default '{}'::jsonb,
    created_at timestamptz not null
);

create index feedback_user on feedback (user_id, created_at desc);

create table processed_event (
    event_id     uuid primary key,
    processed_at timestamptz not null default now()
);
