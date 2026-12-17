-- Keeps the website's API on Render awake from inside the Supabase database: pg_cron runs a job
-- every 10 minutes that asks the API's health endpoint through pg_net. Render puts a free service
-- to sleep after 15 minutes without requests, and GitHub's own schedule skips most 10-minute runs.
--
-- Run by .github/workflows/refresh.yml on every pass with -v health_url=https://<host>/actuator/health
-- (from the API_BASE_URL repository variable). Safe to run again: the extensions are created only
-- if missing, and scheduling a job under the same name replaces it, so a changed address takes over.
-- To stop the pings: select cron.unschedule('jobradar-keep-awake');

-- Where Supabase's documentation creates them.
create extension if not exists pg_cron with schema pg_catalog;
create extension if not exists pg_net with schema extensions;

select 'keep-awake job', cron.schedule(
    'jobradar-keep-awake',
    '*/10 * * * *',
    format($job$select net.http_get(url := %L, timeout_milliseconds := 10000)$job$, :'health_url'));
