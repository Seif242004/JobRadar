-- Read-only report printed after each refresh pass by .github/workflows/refresh.yml, so the public
-- log shows whether postings turned into matches and which events are still waiting. It prints
-- counts only: no user, posting or event contents. Every query checks that its table exists.
do $$
declare
    s text;
    r record;
    n bigint;
    recent bigint;
begin
    if to_regclass('identity.app_user') is not null then
        select count(*) into n from identity.app_user;
        raise notice 'status users: %', n;
    end if;
    if to_regclass('ingestion.posting') is not null then
        select count(*), count(*) filter (where first_seen_at > now() - interval '3 hours')
          into n, recent from ingestion.posting;
        raise notice 'status ingestion postings: % (% first seen in the last 3 hours)', n, recent;
    end if;
    if to_regclass('matching.posting_embedding') is not null then
        select count(*), count(*) filter (where first_seen_at > now() - interval '3 hours')
          into n, recent from matching.posting_embedding;
        raise notice 'status matching postings: % (% first seen in the last 3 hours)', n, recent;
    end if;
    if to_regclass('matching.user_matching_profile') is not null then
        select count(*) into n from matching.user_matching_profile;
        raise notice 'status matching profiles: %', n;
    end if;
    if to_regclass('matching.match') is not null then
        select count(*), count(*) filter (where scored_at > now() - interval '3 hours')
          into n, recent from matching.match;
        raise notice 'status matches: % (% scored in the last 3 hours)', n, recent;
    end if;

    -- The keep-awake job (deploy/free/keep-awake.sql) and how the website answered its pings.
    if to_regclass('cron.job') is not null then
        for r in select active, schedule from cron.job where jobname = 'jobradar-keep-awake' loop
            raise notice 'status keep-awake job: active %, schedule %', r.active, r.schedule;
        end loop;
        for r in select d.status, count(*) as runs, max(d.start_time) as last_run
                 from cron.job_run_details d join cron.job j using (jobid)
                 where j.jobname = 'jobradar-keep-awake' and d.start_time > now() - interval '3 hours'
                 group by d.status loop
            raise notice 'status keep-awake runs in the last 3 hours: % %, last at %', r.runs, r.status, r.last_run;
        end loop;
    end if;
    if to_regclass('net._http_response') is not null then
        for r in select coalesce(status_code::text, case when timed_out then 'timed out' else 'error' end) as answer,
                        count(*) as pings
                 from net._http_response where created > now() - interval '3 hours'
                 group by 1 order by 2 desc loop
            raise notice 'status website answers in the last 3 hours: % x %', r.pings, r.answer;
        end loop;
    end if;

    -- Events not yet delivered, per service and listener, with the oldest one's age.
    foreach s in array array['identity', 'llm_gateway', 'profile', 'ingestion', 'matching', 'tailoring',
                             'application', 'notification', 'agent'] loop
        if to_regclass(format('%I.event_publication', s)) is not null then
            for r in execute format(
                    'select regexp_replace(split_part(listener_id, ''('', 1), ''^.*\.([^.]+\.[^.]+)$'', ''\1'') as listener,
                            count(*) as waiting,
                            date_trunc(''minute'', now() - min(publication_date)) as oldest
                     from %I.event_publication where completion_date is null
                     group by 1 order by 2 desc limit 5', s) loop
                raise notice 'status % waiting events: % for %, oldest %', s, r.waiting, r.listener, r.oldest;
            end loop;
        end if;
    end loop;
end
$$;
