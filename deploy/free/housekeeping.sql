-- Keeps the free Supabase database (500 MB) from filling up. Run after each refresh pass by
-- .github/workflows/refresh.yml. Every statement checks that its table exists, so it is safe on a
-- database that has not run every migration yet, and it is safe to run again.
--
--   1. Delivered events: the outbox keeps each published event, payload included, after delivery.
--      Delivered ones older than a day are only history.
--   2. Event ids each service remembers to skip duplicates: a redelivery comes within minutes, so
--      ids older than 30 days are never needed.
--   3. Matches for postings closed more than 30 days ago, unless the user saved, hid or rated the
--      match (last_feedback), and then the closed postings' copies in matching (each holds a
--      1024-number vector) once no match uses them. The postings themselves stay in ingestion, so
--      applications and their history keep their details.
--   4. Source runs a pass left marked RUNNING when it ran out of time: the process that ran them is
--      gone, so they never finish. Older than an hour, they are closed as FAILED, so the Sources page
--      and the next pass's progress count stop treating them as live.
do $$
declare
    s text;
    n bigint;
begin
    foreach s in array array['identity', 'llm_gateway', 'profile', 'ingestion', 'matching', 'tailoring',
                             'application', 'notification', 'agent'] loop
        if to_regclass(format('%I.event_publication', s)) is not null then
            execute format('delete from %I.event_publication
                            where completion_date is not null and completion_date < now() - interval ''1 day''', s);
            get diagnostics n = row_count;
            raise notice 'housekeeping % delivered events: % deleted', s, n;
        end if;
        if to_regclass(format('%I.processed_event', s)) is not null then
            execute format('delete from %I.processed_event where processed_at < now() - interval ''30 days''', s);
            get diagnostics n = row_count;
            raise notice 'housekeeping % processed event ids: % deleted', s, n;
        end if;
    end loop;

    if to_regclass('matching.match') is not null and to_regclass('matching.posting_embedding') is not null then
        delete from matching.match m
        using matching.posting_embedding p
        where m.posting_id = p.posting_id
          and p.closed_at < now() - interval '30 days'
          and m.last_feedback is null;
        get diagnostics n = row_count;
        raise notice 'housekeeping matching matches for long-closed postings: % deleted', n;

        delete from matching.posting_embedding p
        where p.closed_at < now() - interval '30 days'
          and not exists (select 1 from matching.match m where m.posting_id = p.posting_id);
        get diagnostics n = row_count;
        raise notice 'housekeeping matching long-closed postings: % deleted', n;
    end if;

    if to_regclass('ingestion.source_run') is not null then
        update ingestion.source_run
           set status = 'FAILED',
               error = coalesce(error, 'abandoned: the refresh pass ended before this run finished'),
               finished_at = coalesce(finished_at, now())
         where status = 'RUNNING' and started_at < now() - interval '1 hour';
        get diagnostics n = row_count;
        raise notice 'housekeeping ingestion abandoned source runs: % closed', n;
    end if;
end
$$;

select 'database_size', pg_size_pretty(pg_database_size(current_database()));
