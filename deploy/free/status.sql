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
