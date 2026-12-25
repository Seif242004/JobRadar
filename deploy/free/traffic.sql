-- Read-only report of which SQL statements return the most rows, printed by
-- .github/workflows/refresh.yml. Supabase counts every byte the database sends to a client as egress,
-- so the statements at the top of this list are where the free plan's 5 GB a month goes.
-- It prints statement shapes only (constants are replaced by $1, $2 ...), never row contents.
select 'traffic since', coalesce((select stats_reset::text from extensions.pg_stat_statements_info), 'unknown');

select 'traffic top', s.calls, s.rows,
       round(s.rows::numeric / greatest(s.calls, 1), 1) as rows_per_call,
       round(100.0 * s.rows / greatest(sum(s.rows) over (), 1), 1) as pct_of_rows,
       left(regexp_replace(s.query, '\s+', ' ', 'g'), 240) as statement
from extensions.pg_stat_statements s
where s.dbid = (select oid from pg_database where datname = current_database())
order by s.rows desc
limit 25;

-- The statements run most often: each answer costs a few hundred bytes of protocol overhead even
-- when it returns no rows, so a poll every second adds up over a month.
select 'traffic calls', s.calls, s.rows,
       left(regexp_replace(s.query, '\s+', ' ', 'g'), 200) as statement
from extensions.pg_stat_statements s
where s.dbid = (select oid from pg_database where datname = current_database())
order by s.calls desc
limit 15;

-- Totals, to compare two reports taken some time apart.
select 'traffic totals', sum(s.calls), sum(s.rows)
from extensions.pg_stat_statements s
where s.dbid = (select oid from pg_database where datname = current_database());

-- How wide a row of each large table is on average, to turn row counts into bytes.
select 'traffic width', a.schemaname || '.' || a.tablename as tbl,
       sum(a.avg_width) as avg_row_bytes,
       string_agg(a.attname || '=' || a.avg_width, ' ' order by a.avg_width desc) filter (where a.avg_width > 200)
           as wide_columns
from pg_stats a
where a.schemaname in ('identity', 'profile', 'ingestion', 'matching', 'tailoring', 'application',
                       'notification', 'agent', 'llm_gateway')
group by 1, 2
having sum(a.avg_width) > 300
order by 3 desc;

-- Who is connected right now, and how new the connections are: a client whose connections are all
-- seconds old opens a new one for almost every query, and each opening costs a TLS handshake.
select 'traffic sessions', coalesce(nullif(application_name, ''), '(none)') as app, usename,
       count(*) as connections,
       count(*) filter (where backend_start > now() - interval '1 minute') as opened_last_minute,
       min(now() - backend_start)::text as youngest
from pg_stat_activity
where backend_type = 'client backend' and pid <> pg_backend_pid()
group by 2, 3
order by 4 desc;
