# 04. Data model

Each service owns a PostgreSQL database (`jobradar_<service>`) on a shared cluster, with its own
login role that can only reach its own database. Migrations are Flyway scripts inside the service.
No service joins across databases; a service that needs another's data keeps a local projection fed
by events, or asks over HTTP ([ADR 0004](adr/0004-database-per-service.md)).

Conventions: UUIDv7 primary keys (time-ordered, index-friendly), `created_at`/`updated_at` as
`timestamptz`, `user_id uuid not null` on every per-user table with an index, soft references (no
foreign keys) to rows owned by other services.

## identity

```sql
app_user(id uuid pk, email citext unique, password_hash text, display_name text,
         role text check (role in ('USER','ADMIN')), status text, created_at, last_login_at)
invite(code text pk, created_by uuid, email citext null, expires_at, used_by uuid null, used_at)
refresh_token(id uuid pk, user_id uuid, family_id uuid, token_hash text unique,
              expires_at, revoked_at null, replaced_by uuid null, created_at)
signing_key(kid text pk, private_pem text /* encrypted at rest */, public_jwk jsonb,
            active boolean, created_at, retired_at null)
service_client(client_id text pk, secret_hash text, scopes text[])
deletion_request(user_id uuid pk, requested_at, last_published_at, completed_at null)
```

Refresh tokens rotate on every use; a reused (already replaced) token revokes the whole family.

## profile

```sql
preferences(user_id uuid pk, roles text[], cities text[], remote_ok boolean, levels text[],
            job_types text[], max_posting_age_days int, graduation_date date, updated_at)
bullet(id text, user_id uuid, section text, entry_slug text, text text, tags text[],
       verify boolean, position int, primary key (user_id, id))
cv_header(user_id uuid pk, full_name, headline, email, phone, links jsonb, education jsonb,
          languages jsonb, entries jsonb /* heading, dates, subheading per entry_slug */)
track(id uuid pk, user_id uuid, name text, roles text[], keywords text[], base_cv_id uuid null,
      active boolean, created_at)
bullet_draft(id uuid pk, user_id uuid, origin text check (origin in ('INTERVIEW','PDF_IMPORT','MANUAL')),
             section text, entry_slug text, text text, skills text[], metrics text[],
             source_excerpt text /* the answer or PDF line it came from */, status text
             check (status in ('PENDING','CONFIRMED','REJECTED')), bullet_id text null, created_at)
cv_suggestion(id uuid pk, user_id uuid, bullet_id text, before_text text, after_text text,
              rationale text, flags text[] /* NEW_SKILL, NEW_NUMBER, NEW_ENTITY */, status text
              check (status in ('PENDING','ACCEPTED','REJECTED')), created_at, decided_at null)
base_cv(id uuid pk, user_id uuid, name text, focus text, created_at)
base_cv_bullet(base_cv_id uuid, bullet_id text, position int)
watchlist_entry(user_id uuid, company_name text, careers_url text, primary key (user_id, company_name))
```

Bullet IDs are stable strings from the seed file (`exp-e-and-api-1`), so a CV version stays traceable
after re-imports. Bullets created from a confirmed draft get a generated ID with the same shape. An
accepted suggestion rewrites the bullet's text in place under the same ID; the old text stays in
`cv_suggestion.before_text`, so the change can be undone. An uploaded PDF is never stored: only the
drafts parsed from it, each with the excerpt it came from.

## ingestion

```sql
company(id uuid pk, name text, normalized_name text unique, careers_url, ats_type, board_token,
        last_resolved_at)
source(key text pk, kind text, schedule text, enabled boolean, rate_limit_per_hour int, last_run_at)
source_run(id uuid pk, source_key text, started_at, finished_at, items_found int, new_items int,
           errors int, error_sample text)
posting(id uuid pk, company_id uuid, source_key text, source_id text, title, location,
        remote_policy, level, job_type, language, description text, apply_channel, apply_target,
        source_url, deadline date null, posted_at null, first_seen_at, content_hash text,
        trust_score real, trust_flags text[], status text, listing_hash text, unique (source_key, source_id))
posting_alias(source text, external_id text, posting_id uuid, listing_hash text, primary key (source, external_id))
create index on posting (first_seen_at desc);
create index on posting using gin (to_tsvector('simple', title || ' ' || company_name || ' ' || location));
```

`listing_hash` is a fingerprint of everything the listing would store (`ListingFingerprint`). A run asks for
the fingerprints of all its listings at once and marks the unchanged ones as seen in one statement; only new
and changed postings are read and written whole. `posting_alias` keeps the fingerprint of a listing that was
merged into another source's posting.

## matching

```sql
posting_embedding(posting_id uuid pk, model text, embedding halfvec(1024), posting_snapshot jsonb,
                  brief text /* the two lines a job card shows */, created_at)
bullet_embedding(user_id uuid, bullet_id text, model text, embedding halfvec(1024),
                 text_hash text, primary key (user_id, bullet_id))
user_matching_profile(user_id uuid pk, preferences jsonb, rules_version int, updated_at)   -- projection of profile.changed
match(user_id uuid, posting_id uuid, track_id uuid null, eligible boolean, ineligible_reason text, embedding_fit real,
      ranker_score real, llm_fit real, fit_score real, reason text, band text, priority real,
      features jsonb /* the ranker feature vector as scored, for training */,
      scored_at, notified boolean, primary key (user_id, posting_id))
feedback(id uuid pk, user_id uuid, posting_id uuid, kind text, created_at)
processed_event(event_id uuid pk, processed_at)
create index on match (user_id, band, priority desc);
```

A posting that a user's filters turn down has no `match` row, unless the user acted on it: the filters are
cheap, so `MatchLookup` runs them again when someone opens such a posting. With a row for every (user,
posting) pair, 98% of the table was verdicts nobody saw, and it grew with users times postings.

There is no nearest-neighbour index. Scoring compares a posting with one user's few dozen bullets, and semantic
search compares a query with a few thousand open postings; both are exact scans that take milliseconds.

## tailoring

```sql
cv_version(id uuid pk, user_id uuid, posting_id uuid, bullet_ids text[], model text,
           validator_report jsonb, pdf_key text, page_count int, ats_score real, created_at)
ats_report(user_id uuid, posting_id uuid, base_cv_id uuid, score real, matched text[],
           missing text[], created_at, primary key (user_id, posting_id, base_cv_id))
```

## application

```sql
application(id uuid pk, user_id uuid, posting_id uuid, cv_version_id uuid null, channel text,
            target text, status text, approved_at, sent_at, follow_up_at, created_at, updated_at,
            unique (user_id, posting_id))
application_event(id uuid pk, application_id uuid, from_status, to_status, actor text, note,
                  occurred_at)                                      -- append-only
gmail_link(user_id uuid pk, token_ref text /* secret store key, never the token */, label text)
```

## notification

```sql
channel_subscription(id uuid pk, user_id uuid, kind text, target_ref text, enabled boolean,
                     quiet_hours int4range null)
notification(id uuid pk, user_id uuid, kind text, posting_id uuid null, title, body, deep_link,
             sent_at, read_at null, channel text)
digest_run(user_id uuid, day date, sent_at, primary key (user_id, day))
```

## llm-gateway

```sql
usage_record(id uuid pk, user_id uuid null, caller text, task text, provider text, model text,
             prompt_tokens int, completion_tokens int, cost_usd numeric(10,6), latency_ms int,
             outcome text, cached boolean, created_at)
budget(scope text pk /* 'global' or user id */, daily_usd numeric, daily_calls int)
```

## agent

```sql
conversation(id uuid pk, user_id uuid, title text, created_at, updated_at)
message(id uuid pk, conversation_id uuid, role text, content text, tool_calls jsonb, tool_call_id,
        created_at)
agent_run(id uuid pk, conversation_id uuid, user_id uuid, prompt_version text, model text,
          steps int, prompt_tokens int, completion_tokens int, status text, started_at, finished_at)
agent_step(id uuid pk, run_id uuid, idx int, kind text /* llm|tool */, name text, input jsonb,
           output jsonb, latency_ms int, error text)
```

## Deleting a user

`DELETE /users/me` in identity publishes `user.deleted`. Every service has a consumer that deletes all
rows with that `user_id` (and the tailoring service deletes the user's PDFs). A nightly job in
identity re-publishes `user.deleted` for any deletion younger than seven days, so a service that was
down still catches up (consumers are idempotent).
