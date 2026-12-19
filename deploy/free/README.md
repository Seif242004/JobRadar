# deploy/free

SQL scripts for the free split deploy (Supabase, Render, GitHub Actions and Pages; see
[21 · Free split deploy](../../docs/v2/21-free-split-deploy.md)). The hourly
[refresh workflow](../../.github/workflows/refresh.yml) runs them against the Supabase database:

| File | What it does |
|---|---|
| `status.sql` | Read-only counts printed after each refresh: users, postings, matches, events still waiting, database size |
| `housekeeping.sql` | Deletes delivered events, old duplicate-check ids and matches for postings closed over 30 days ago |
| `keep-awake.sql` | Schedules a Supabase cron job that pings the Render API every 10 minutes so the site wakes fast |
