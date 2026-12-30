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
        select count(*) into recent from identity.app_user_role where role = 'ADMIN';
        raise notice 'status users: % (% admin)', n, recent;
    end if;
    -- Sign-in health: a new signing key on every start, or many sessions ended early, means people
    -- get signed out. A refresh rotates a token; a session ends early on sign-out or token reuse.
    if to_regclass('identity.signing_key') is not null then
        select count(*), count(*) filter (where created_at > now() - interval '24 hours')
          into n, recent from identity.signing_key;
        raise notice 'status signing keys: % (% made in the last 24 hours)', n, recent;
    end if;
    if to_regclass('identity.refresh_token') is not null then
        select count(distinct family_id) filter (where revoked_at is null and expires_at > now()),
               count(*) filter (where replaced_by is not null and revoked_at > now() - interval '24 hours')
          into n, recent from identity.refresh_token;
        raise notice 'status sessions: % open (% refreshes in the last 24 hours)', n, recent;
        select count(distinct family_id) into n from identity.refresh_token
         where replaced_by is null and revoked_at > now() - interval '24 hours';
        raise notice 'status sessions ended by sign-out or token reuse in the last 24 hours: %', n;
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
        -- What the open jobs in Egypt are about, and how many of them are for people starting out.
        for r in select coalesce(field, 'not read yet') as field, count(*) as jobs,
                        count(*) filter (where first_seen_at > now() - interval '3 hours') as added,
                        count(*) filter (where title ~* '\m(intern|internship|trainee|junior|graduates?|fresh|entry|associate|student)') as early
                 from matching.posting_embedding
                 where closed_at is null and country = 'Egypt' group by 1 order by 2 desc loop
            raise notice 'status open jobs in Egypt, %: % (% early career, % first seen in the last 3 hours)',
                r.field, r.jobs, r.early, r.added;
        end loop;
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
    -- What each account's Radar and Matches would show, so an empty screen can be told from an empty list.
    -- Accounts are numbered by age and never named.
    if to_regclass('matching.match') is not null and to_regclass('matching.user_matching_profile') is not null
       and to_regclass('identity.app_user') is not null and to_regclass('profile.preferences') is not null
       and to_regclass('matching.bullet_embedding') is not null then
        for r in
            select row_number() over (order by u.created_at) as nr,
                   f.preferences is not null as known, p.onboarding_completed_at is not null as set_up,
                   coalesce(f.preferences ->> 'aiConsent', 'false') as ai, coalesce(f.preferences ->> 'maxPostingAgeDays', '-') as days,
                   (select count(*) from matching.bullet_embedding b where b.user_id = u.id) as lines,
                   m.listed, m.inside, m.unscored, m.dealt, m.hidden, m.closed, m.last_scored,
                   (select round(extract(epoch from now() - max(t.issued_at)) / 3600, 1) from identity.refresh_token t
                    where t.user_id = u.id) as seen,
                   (select string_agg(h.day || ': ' || h.n, ', ' order by h.day)
                    from (select to_char(b.created_at, 'MM-DD HH24"h"') as day, count(*) as n from matching.feedback b
                          where b.user_id = u.id and b.kind = 'HIDDEN' group by 1 order by 1 desc limit 8) h) as hid
            from identity.app_user u
            left join profile.preferences p on p.user_id = u.id
            left join matching.user_matching_profile f on f.user_id = u.id
            left join lateral (
                select count(*) filter (where m.eligible and q.closed_at is null and m.last_feedback is distinct from 'HIDDEN') as listed,
                       count(*) filter (where m.eligible and q.closed_at is null and m.last_feedback is distinct from 'HIDDEN'
                           and coalesce(q.posted_at, q.first_seen_at)
                               > now() - make_interval(days => coalesce((f.preferences ->> 'maxPostingAgeDays')::int, 21))) as inside,
                       count(*) filter (where m.eligible and m.fit_score is null) as unscored,
                       count(*) filter (where m.last_feedback in ('SKIPPED', 'APPLIED')) as dealt,
                       count(*) filter (where m.last_feedback = 'HIDDEN') as hidden,
                       count(*) filter (where q.closed_at is not null) as closed,
                       round(extract(epoch from now() - max(m.scored_at)) / 3600) as last_scored
                from matching.match m join matching.posting_embedding q on q.posting_id = m.posting_id
                where m.user_id = u.id) m on true
            order by 1 loop
            raise notice 'status account %: % listed (% inside its % days), % without a fit, % dealt with, % hidden, % closed; last scored % h ago; matching knows it %, set up %, AI %, % CV lines; last seen % h ago; hid jobs on %',
                r.nr, r.listed, r.inside, r.days, r.unscored, r.dealt, r.hidden, r.closed, r.last_scored, r.known, r.set_up,
                r.ai, r.lines, r.seen, coalesce(r.hid, '-');
        end loop;
    end if;
    -- Tailored CVs of the last 7 days: how many finished, how the bullets were chosen and which renderer
    -- drew the PDF, and the reasons of the failed ones (fixed sentences written by tailoring-service).
    if to_regclass('tailoring.cv_version') is not null then
        for r in select status, coalesce(selection_method, '-') as method, coalesce(renderer, '-') as renderer,
                        count(*) as cvs
                 from tailoring.cv_version where created_at > now() - interval '7 days'
                 group by 1, 2, 3 order by 4 desc loop
            raise notice 'status tailored CVs in the last 7 days: % %, chosen by %, drawn by %',
                r.cvs, r.status, r.method, r.renderer;
        end loop;
        for r in select left(coalesce(error, 'no reason'), 80) as reason, count(*) as cvs
                 from tailoring.cv_version
                 where status = 'FAILED' and created_at > now() - interval '7 days'
                 group by 1 order by 2 desc limit 5 loop
            raise notice 'status tailored CVs failed in the last 7 days: % x %', r.cvs, r.reason;
        end loop;
    end if;

    -- AI calls of the last 7 days by what they were for, and how they ended. Tailoring on request, cold e-mails
    -- and the Copilot run only on the website's server, so calls answered by "mock" there mean that server has
    -- no AI key, and timeouts mean it has one but the model was too slow.
    if to_regclass('llm_gateway.usage_record') is not null then
        for r in select purpose, provider, model, outcome, cached, count(*) as calls,
                        round(percentile_cont(0.5) within group (order by latency_ms)::numeric / 1000, 1) as usual,
                        round(max(latency_ms) / 1000.0, 1) as longest, max(output_tokens) as tokens,
                        date_trunc('hour', max(created_at)) as last_call
                 from llm_gateway.usage_record where created_at > now() - interval '7 days'
                 group by 1, 2, 3, 4, 5 order by 1, calls desc limit 60 loop
            raise notice 'status AI %: % x % from %/%, usually % s, longest % s, up to % tokens, last %',
                r.purpose, r.calls, case when r.cached then 'kept answer' else r.outcome end, r.provider, r.model,
                r.usual, r.longest, r.tokens, r.last_call;
        end loop;
    end if;

    -- Which sources keep rewriting jobs: each "changed" is one whole posting read, written and scored again.
    if to_regclass('ingestion.source_run') is not null then
        for r in select source_key, count(*) as runs, sum(fetched) as listed, sum(created) as added, sum(updated) as changed
                 from ingestion.source_run where started_at > now() - interval '24 hours'
                 group by source_key having sum(updated) > 0 order by sum(updated) desc limit 15 loop
            raise notice 'status source %: % runs in 24 hours, % listed, % new, % changed',
                r.source_key, r.runs, r.listed, r.added, r.changed;
        end loop;
    end if;

    -- Sources first read in the last 3 days: whether they bring jobs. A followed company is not named.
    if to_regclass('ingestion.source_run') is not null then
        for r in select case when s.config ? 'trackedBy' then 'a followed company' else s.key end as source, x.runs, x.listed, x.added,
                        round(x.seconds) as seconds,
                        (select count(*) from ingestion.posting p where p.source_key = s.key and p.closed_at is null) as open
                 from ingestion.source s
                 join (select source_key, count(*) as runs, max(fetched) as listed, sum(created) as added,
                              max(extract(epoch from finished_at - started_at)) as seconds, min(started_at) as first_run
                       from ingestion.source_run group by source_key) x on x.source_key = s.key
                 where x.first_run > now() - interval '3 days'
                 order by open desc, 1 loop
            raise notice 'status new source %: % runs, longest % seconds, % listed, % new, % open now',
                r.source, r.runs, r.seconds, r.listed, r.added, r.open;
        end loop;
    end if;

    -- Every source that is not simply working: switched off, paused, never run, or its last run failed.
    -- Companies people chose to follow are counted, not named.
    if to_regclass('ingestion.source') is not null then
        for r in select case when s.config ? 'trackedBy' then 'a followed company' else s.key end as source,
                        case when s.paused then 'paused' when not s.enabled then 'off'
                             when last.status is null then 'never run' else lower(last.status) end as state,
                        count(*) as sources
                 from ingestion.source s
                 left join lateral (select status from ingestion.source_run x where x.source_key = s.key
                                    order by started_at desc limit 1) last on true
                 where s.paused or not s.enabled or last.status is distinct from 'SUCCEEDED'
                 group by 1, 2 order by 2, 1 loop
            raise notice 'status source % is % (%)', r.source, r.state, r.sources;
        end loop;
        select count(*), count(*) filter (where enabled and not paused) into n, recent from ingestion.source;
        raise notice 'status sources: % (% on)', n, recent;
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
