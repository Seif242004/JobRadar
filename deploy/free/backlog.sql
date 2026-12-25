-- Keeps a backlog of undelivered events from being read again in full on every start. Run before each
-- refresh pass by .github/workflows/refresh.yml.
--
-- To send old events again, Spring Modulith first loads every undelivered event of the service, payload
-- included. A pass delivers at most 400 of them, so while a backlog lasted, each pass read all of it for
-- those 400: on 2026-12-18 that was 17,000 events a time, and about 5 GB of egress in all.
--
-- So at most 400 per service are left where Modulith looks, the oldest first. The rest wait, marked
-- ABANDONED (a status of Modulith's own that it does not load), and come back in later passes as there is
-- room. Everything happens inside the database: nothing is sent to the client and no event is lost.
do $$
declare
    s text;
    room constant bigint := 400;
    waiting bigint;
    n bigint;
begin
    foreach s in array array['identity', 'llm_gateway', 'profile', 'ingestion', 'matching', 'tailoring',
                             'application', 'notification', 'agent'] loop
        if to_regclass(format('%I.event_publication', s)) is null then
            continue;
        end if;
        execute format('select count(*) from %I.event_publication where completion_date is null', s) into waiting;
        if waiting > room then
            execute format('update %1$I.event_publication set status = ''ABANDONED'', completion_date = now()
                            where id in (select id from %1$I.event_publication where completion_date is null
                                         order by publication_date, id offset $1)', s) using room;
            get diagnostics n = row_count;
            raise notice 'backlog % events: % set aside for later passes', s, n;
        elsif waiting < room then
            execute format('update %1$I.event_publication set status = ''FAILED'', completion_date = null
                            where id in (select id from %1$I.event_publication where status = ''ABANDONED''
                                         order by publication_date, id limit $1)', s) using room - waiting;
            get diagnostics n = row_count;
            if n > 0 then
                raise notice 'backlog % events: % brought back', s, n;
            end if;
        end if;
    end loop;
end
$$;
