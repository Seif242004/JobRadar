-- Read-only report of what fills the free Supabase database (500 MB), printed by
-- .github/workflows/refresh.yml. Sizes and counts only: no user, posting or event contents.
select 'storage database', pg_size_pretty(pg_database_size(current_database()));
select 'storage extension', extname, extversion from pg_extension where extname in ('vector', 'pg_cron', 'pg_net');

-- Every table over 200 kB: its rows, its indexes and the text and vectors PostgreSQL keeps out of
-- line (toast). Dead rows are space that vacuum has freed or will free for reuse, not returned.
select 'storage table', s.schemaname || '.' || s.relname as tbl,
       pg_size_pretty(pg_total_relation_size(s.relid)) as total,
       pg_size_pretty(pg_relation_size(s.relid)) as rows_kept_in_line,
       pg_size_pretty(coalesce(pg_relation_size(nullif(c.reltoastrelid, 0)), 0)) as toast,
       pg_size_pretty(pg_indexes_size(s.relid)) as indexes,
       s.n_live_tup as live, s.n_dead_tup as dead,
       coalesce(to_char(greatest(s.last_autovacuum, s.last_vacuum), 'MM-DD HH24:MI'), 'never') as vacuumed
from pg_stat_all_tables s
join pg_class c on c.oid = s.relid
where s.schemaname not in ('pg_toast', 'information_schema')
  and pg_total_relation_size(s.relid) > 200 * 1024
order by pg_total_relation_size(s.relid) desc
limit 40;

-- Indexes over 200 kB and how often a query has used them: a large one with no scans is wasted space.
select 'storage index', i.schemaname || '.' || i.indexrelname as idx,
       pg_size_pretty(pg_relation_size(i.indexrelid)) as size, i.idx_scan as scans
from pg_stat_user_indexes i
where i.schemaname in ('identity', 'profile', 'ingestion', 'matching', 'tailoring', 'application',
                       'notification', 'agent', 'llm_gateway')
  and pg_relation_size(i.indexrelid) > 200 * 1024
order by pg_relation_size(i.indexrelid) desc
limit 40;

-- What the big tables hold. Each block checks that its table exists, so a fresh database works too.
do $$
declare
    r record;
begin
    if to_regclass('ingestion.posting') is not null then
        for r in select count(*) as postings,
                        count(*) filter (where closed_at is not null) as closed,
                        count(*) filter (where closed_at < now() - interval '7 days') as closed_week,
                        pg_size_pretty(sum(octet_length(description))) as text_raw,
                        pg_size_pretty(sum(pg_column_size(description))) as text_stored,
                        pg_size_pretty(sum(pg_column_size(search))) as search_stored,
                        round(avg(octet_length(description))) as text_avg
                 from ingestion.posting loop
            raise notice 'storage postings: % (% closed, % closed over a week ago), text % raw and % stored, search column %, % bytes of text each',
                r.postings, r.closed, r.closed_week, r.text_raw, r.text_stored, r.search_stored, r.text_avg;
        end loop;
        for r in select first_seen_at::date as day, count(*) as n from ingestion.posting
                 where first_seen_at > now() - interval '10 days' group by 1 order by 1 loop
            raise notice 'storage postings first seen on %: %', r.day, r.n;
        end loop;
        for r in select source, count(*) as n, count(*) filter (where closed_at is null) as open,
                        pg_size_pretty(sum(pg_column_size(description))) as text_stored
                 from ingestion.posting group by 1 order by 2 desc loop
            raise notice 'storage postings from %: %, % open, text %', r.source, r.n, r.open, r.text_stored;
        end loop;
    end if;
    if to_regclass('matching.posting_embedding') is not null then
        for r in select coalesce(embedding_model, 'none') as model, count(*) as n,
                        pg_size_pretty(sum(pg_column_size(embedding))) as vectors,
                        pg_size_pretty(sum(pg_column_size(description))) as text_stored
                 from matching.posting_embedding group by 1 order by 2 desc loop
            raise notice 'storage vectors by %: % postings, vectors %, text copy %', r.model, r.n, r.vectors, r.text_stored;
        end loop;
    end if;
    if to_regclass('matching.match') is not null then
        for r in select eligible, count(*) as n, count(*) filter (where last_feedback is not null) as rated,
                        round(avg(pg_column_size(m.*))) as row_bytes,
                        round(avg(pg_column_size(features))) as features,
                        round(avg(pg_column_size(explanation))) as explanation,
                        count(*) filter (where fit_score < 40) as under40,
                        count(*) filter (where fit_score between 40 and 60) as under60
                 from matching.match m group by 1 loop
            raise notice 'storage matches eligible %: % (% rated, % bytes each: features %, explanation %), % under 40, % from 40 to 60',
                r.eligible, r.n, r.rated, r.row_bytes, r.features, r.explanation, r.under40, r.under60;
        end loop;
    end if;
end
$$;
