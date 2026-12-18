-- The apply-link check (docs/v2/18-job-sources.md): when each open posting's apply page was last
-- looked at, and how many checks in a row found it closed. Expand-only: older releases ignore both.
alter table posting
    add column link_checked_at timestamptz,
    add column link_misses     integer not null default 0;

create index posting_open_link_check on posting (link_checked_at nulls first)
    where closed_at is null and apply_url is not null;
