-- Keep ingestion's trust verdict as it gave it, not only the score: ingestion decides what is low trust
-- (a pay-to-apply posting is, whatever its score), and its flags are the reason a user is shown.
alter table posting_embedding
    add column low_trust   boolean not null default false,
    add column trust_flags text[]  not null default '{}';
