-- Gives back the space of small tables that are mostly empty pages. Run after housekeeping.sql by
-- .github/workflows/refresh.yml, one statement at a time (VACUUM cannot run inside a transaction).
--
-- PostgreSQL reuses the space of deleted rows but rarely returns it: the outbox held 6 events in 12 MB.
-- Only tables where three quarters of the pages are empty and at least 2 MB would come back, and never one
-- over 60 MB, so each rewrite takes well under a second. It locks the table for that moment; when the table
-- is busy the statement gives up after 5 seconds and the next pass tries again.
set lock_timeout = '5s';
set statement_timeout = '60s';

select format('vacuum (full, analyze) %I.%I', t.schemaname, t.relname)
from pg_stat_user_tables t
join lateral (
    -- Row header and line pointer (28 bytes) plus the average width of each column.
    select 28 + coalesce(sum(a.avg_width), 100) as row_bytes
    from pg_stats a where a.schemaname = t.schemaname and a.tablename = t.relname
) w on true
where t.schemaname in ('identity', 'profile', 'ingestion', 'matching', 'tailoring', 'application',
                       'notification', 'agent', 'llm_gateway')
  and pg_total_relation_size(t.relid) < 60 * 1024 * 1024
  and pg_relation_size(t.relid) > 2 * 1024 * 1024
  and t.n_live_tup * w.row_bytes < pg_relation_size(t.relid) / 4
order by pg_relation_size(t.relid) desc
\gexec
