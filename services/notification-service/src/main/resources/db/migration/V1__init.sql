-- notification-service schema. Nothing here references another service's data: postings and
-- applications are known only by id (events are thin), and a user's rows are erased together on
-- user.deleted. Times are timestamptz; local wall-clock settings (quiet hours, digest time) are `time`
-- interpreted in the user's own time zone.

-- How and when one user wants to be told. Created on user.registered, or lazily on first use.
create table notification_preference (
    user_id           uuid primary key,
    email             text,
    timezone          text        not null default 'Africa/Cairo',
    quiet_start       time,
    quiet_end         time,
    daily_push_cap    int         not null default 10 check (daily_push_cap between 0 and 100),
    digest_enabled    boolean     not null default true,
    digest_time       time        not null default '08:00',
    apply_now_min_fit int         not null default 85 check (apply_now_min_fit between 50 and 100),
    ntfy_enabled      boolean     not null default true,
    telegram_enabled  boolean     not null default true,
    email_enabled     boolean     not null default true,
    web_push_enabled  boolean     not null default true,
    created_at        timestamptz not null,
    updated_at        timestamptz not null,
    version           bigint      not null default 0,
    check ((quiet_start is null) = (quiet_end is null))
);

-- One place a user receives pushes: an ntfy topic, a Telegram chat, an email address or a browser.
create table channel_subscription (
    id              uuid primary key,
    user_id         uuid        not null,
    kind            text        not null check (kind in ('NTFY', 'TELEGRAM', 'EMAIL', 'WEB_PUSH')),
    target          text        not null,
    p256dh          text,
    auth_secret     text,
    enabled         boolean     not null,
    disabled_reason text,
    created_at      timestamptz not null,
    updated_at      timestamptz not null,
    version         bigint      not null default 0,
    unique (user_id, kind, target)
);

-- The in-app notification; the bell and the list read it. dedupe_key makes "never twice for the same
-- thing" a database guarantee (nulls are distinct, so test messages and the like may repeat).
create table notification (
    id         uuid primary key,
    user_id    uuid        not null,
    kind       text        not null,
    title      text        not null,
    body       text,
    link       text,
    posting_id uuid,
    dedupe_key text,
    pushed     boolean     not null default false,
    read_at    timestamptz,
    created_at timestamptz not null,
    unique (user_id, dedupe_key)
);
-- Keyset pages: newest first by the time-ordered UUIDv7 id.
create index notification_user_page_idx on notification (user_id, id desc);
create index notification_user_unread_idx on notification (user_id) where read_at is null;
create index notification_user_pushed_idx on notification (user_id, created_at) where pushed;

-- One notification on one channel subscription. Each row retries on its own, so a failing channel never
-- blocks another. The subscription may be deleted later; the delivery stays as history.
create table delivery (
    id              uuid primary key,
    notification_id uuid        not null references notification (id) on delete cascade,
    user_id         uuid        not null,
    subscription_id uuid        references channel_subscription (id) on delete set null,
    channel         text        not null,
    status          text        not null check (status in ('PENDING', 'SENDING', 'SENT', 'FAILED', 'SKIPPED')),
    attempts        int         not null default 0,
    next_attempt_at timestamptz not null,
    lease_until     timestamptz,
    last_error      text,
    sent_at         timestamptz,
    created_at      timestamptz not null,
    updated_at      timestamptz not null
);
create index delivery_due_idx on delivery (next_attempt_at) where status = 'PENDING';
create index delivery_lease_idx on delivery (lease_until) where status = 'SENDING';
create index delivery_notification_idx on delivery (notification_id);

-- Correlates match.scored and cv.tailored for one (user, posting), which arrive in either order.
create table alert_candidate (
    user_id         uuid        not null,
    posting_id      uuid        not null,
    band            text,
    eligible        boolean     not null default false,
    fit_score       double precision,
    posted_at       timestamptz,
    first_scored_at timestamptz,
    cv_version_id   uuid,
    ats_score       double precision,
    outcome         text check (outcome in ('APPLY_NOW', 'HOT_PUSH', 'WARM_BATCH')),
    recheck_at      timestamptz,
    updated_at      timestamptz not null,
    primary key (user_id, posting_id)
);
create index alert_candidate_recheck_idx on alert_candidate (recheck_at) where recheck_at is not null;
create index alert_candidate_digest_idx on alert_candidate (user_id, first_scored_at);

-- Warm matches waiting for the next three-hourly batch.
create table pending_batch (
    user_id    uuid        not null,
    posting_id uuid        not null,
    fit_score  double precision,
    queued_at  timestamptz not null,
    batched_at timestamptz,
    primary key (user_id, posting_id)
);
create index pending_batch_open_idx on pending_batch (user_id) where batched_at is null;

-- One digest per user and local day; the primary key stops a second instance or a retry from sending
-- it twice.
create table digest_run (
    user_id           uuid        not null,
    day               date        not null,
    started_at        timestamptz not null,
    sent_at           timestamptz,
    notification_id   uuid,
    new_hot           int,
    new_warm          int,
    pending_approvals int,
    follow_ups_due    int,
    primary key (user_id, day)
);

-- A local read model of the user's applications, built from application.* events, so the digest counts
-- the review queue and due follow-ups without calling application-service.
create table application_view (
    application_id        uuid primary key,
    user_id               uuid        not null,
    posting_id            uuid,
    status                text        not null,
    sent_at               timestamptz,
    follow_up_notified_at timestamptz,
    updated_at            timestamptz not null
);
create index application_view_user_idx on application_view (user_id, status);

-- Telegram one-time binding codes; only the SHA-256 of the code is stored.
create table telegram_binding (
    code_hash       text primary key,
    user_id         uuid        not null,
    created_at      timestamptz not null,
    expires_at      timestamptz not null,
    bound_at        timestamptz,
    subscription_id uuid
);
create index telegram_binding_user_idx on telegram_binding (user_id);

-- Kafka idempotency (IdempotentConsumer).
create table processed_event (
    event_id     uuid primary key,
    processed_at timestamptz not null default now()
);
