-- Keeps the free Supabase database (500 MB) from filling up. Run after each refresh pass by
-- .github/workflows/refresh.yml. Every statement checks that its table exists, so it is safe on a
-- database that has not run every migration yet, and it is safe to run again.
--
-- What it removes, and when:
--   1. Delivered events after a day, and events that could not be delivered in 7 days (each pass has
--      tried them again by then). The ids kept to skip duplicates also go after 7 days.
--   2. Verdicts nobody sees: (user, posting) pairs the user's filters turned down, unless the user acted
--      on them, and the empty alert rows they left. The app works the reason out again when asked.
--   3. Matches of postings closed for 7 days, unless the user acted on them.
--   4. Matching's copy of the text and vector of postings closed for 2 days (a posting that opens again
--      gets both back), and the whole copy after 14 days once no match uses it.
--   5. Postings closed for 14 days that nobody saved, hid, rated, applied to, made a CV for, was notified
--      about or added by hand. Anything a user touched keeps its posting for good.
--   6. Records of source runs after 14 days, and the ping log after 3 days.
--   7. Source runs a pass left marked RUNNING when it ran out of time: older than an hour, they are
--      closed as FAILED, so the Sources page and the next pass's count stop treating them as live.
-- Accounts, profiles, CVs, applications, saved jobs and notifications are never touched.
do $$
declare
    s text;
    n bigint;
begin
    foreach s in array array['identity', 'llm_gateway', 'profile', 'ingestion', 'matching', 'tailoring',
                             'application', 'notification', 'agent'] loop
        if to_regclass(format('%I.event_publication', s)) is not null then
            -- ABANDONED ones are only waiting their turn (backlog.sql): their age counts from publication.
            execute format('delete from %I.event_publication
                            where (completion_date < now() - interval ''1 day'' and status is distinct from ''ABANDONED'')
                               or (publication_date < now() - interval ''7 days''
                                   and (completion_date is null or status = ''ABANDONED''))', s);
            get diagnostics n = row_count;
            raise notice 'housekeeping % events: % deleted', s, n;
        end if;
        if to_regclass(format('%I.processed_event', s)) is not null then
            execute format('delete from %I.processed_event where processed_at < now() - interval ''7 days''', s);
            get diagnostics n = row_count;
            raise notice 'housekeeping % processed event ids: % deleted', s, n;
        end if;
    end loop;

    if to_regclass('matching.match') is not null and to_regclass('matching.posting_embedding') is not null then
        delete from matching.match where not eligible and last_feedback is null;
        get diagnostics n = row_count;
        raise notice 'housekeeping matching verdicts nobody sees: % deleted', n;

        delete from matching.match m
        using matching.posting_embedding p
        where m.posting_id = p.posting_id
          and p.closed_at < now() - interval '7 days'
          and m.last_feedback is null;
        get diagnostics n = row_count;
        raise notice 'housekeeping matching matches for closed postings: % deleted', n;

        update matching.posting_embedding
           set embedding = null, embedding_model = null, embedded_at = null, description = null
         where closed_at < now() - interval '2 days' and (embedding is not null or description is not null);
        get diagnostics n = row_count;
        raise notice 'housekeeping matching text and vectors of closed postings: % cleared', n;

        delete from matching.posting_embedding p
        where p.closed_at < now() - interval '14 days'
          and not exists (select 1 from matching.match m where m.posting_id = p.posting_id);
        get diagnostics n = row_count;
        raise notice 'housekeeping matching closed postings: % deleted', n;
    end if;

    if to_regclass('notification.alert_candidate') is not null then
        delete from notification.alert_candidate
         where not eligible and outcome is null and cv_version_id is null and recheck_at is null;
        get diagnostics n = row_count;
        raise notice 'housekeeping notification empty alert rows: % deleted', n;
    end if;

    -- Only when every table that can point at a posting is there to be asked.
    if to_regclass('ingestion.posting') is not null and to_regclass('matching.match') is not null
       and to_regclass('matching.feedback') is not null and to_regclass('application.application') is not null
       and to_regclass('application.cv_version_ref') is not null and to_regclass('tailoring.cv_version') is not null
       and to_regclass('tailoring.ats_report') is not null and to_regclass('notification.notification') is not null then
        delete from ingestion.posting p
        where p.closed_at < now() - interval '14 days'
          and p.submitted_by is null
          and not exists (select 1 from matching.match m where m.posting_id = p.id)
          and not exists (select 1 from matching.feedback f where f.posting_id = p.id)
          and not exists (select 1 from application.application a where a.posting_id = p.id)
          and not exists (select 1 from application.cv_version_ref r where r.posting_id = p.id)
          and not exists (select 1 from tailoring.cv_version v where v.posting_id = p.id)
          and not exists (select 1 from tailoring.ats_report t where t.posting_id = p.id)
          and not exists (select 1 from notification.notification i where i.posting_id = p.id);
        get diagnostics n = row_count;
        raise notice 'housekeeping ingestion closed postings nobody used: % deleted', n;
    end if;

    if to_regclass('ingestion.source_run') is not null then
        delete from ingestion.source_run where started_at < now() - interval '14 days';
        get diagnostics n = row_count;
        raise notice 'housekeeping ingestion source runs: % deleted', n;

        update ingestion.source_run
           set status = 'FAILED',
               error = coalesce(error, 'abandoned: the refresh pass ended before this run finished'),
               finished_at = coalesce(finished_at, now())
         where status = 'RUNNING' and started_at < now() - interval '1 hour';
        get diagnostics n = row_count;
        raise notice 'housekeeping ingestion abandoned source runs: % closed', n;
    end if;

    if to_regclass('cron.job_run_details') is not null then
        begin
            execute 'delete from cron.job_run_details where end_time < now() - interval ''3 days''';
            get diagnostics n = row_count;
            raise notice 'housekeeping ping log: % deleted', n;
        exception when insufficient_privilege then
            raise notice 'housekeeping ping log: not allowed here';
        end;
    end if;
end
$$;

select 'database_size', pg_size_pretty(pg_database_size(current_database()));
