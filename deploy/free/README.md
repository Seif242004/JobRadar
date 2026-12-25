# deploy/free

SQL scripts for the free split deploy (Supabase, Render, GitHub Actions and Pages; see
[21 · Free split deploy](../../docs/v2/21-free-split-deploy.md)). The hourly
[refresh workflow](../../.github/workflows/refresh.yml) runs them against the Supabase database:

| File | What it does |
|---|---|
| `status.sql` | Read-only counts printed after each refresh: users, postings, matches, events still waiting, database size |
| `storage.sql` | Read-only: the size of every table and index, and what the big ones hold |
| `traffic.sql` | Read-only: which statements send the most data, and who is connected |
| `backlog.sql` | Before each pass: leaves at most 400 undelivered events per service where the pass loads them |
| `housekeeping.sql` | After each pass: deletes what nobody needs any more; its first lines list what and when |
| `compact.sql` | After that: gives back the space of small tables that are mostly empty |
| `keep-awake.sql` | Schedules a Supabase cron job that pings the Render API every 10 minutes so the site wakes fast |
