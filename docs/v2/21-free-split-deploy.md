# 21 · Free deploy split across Supabase, Render, GitHub Actions and Pages

JobRadar runs online for $0 with no card, on four free services that each do one job:

| Part | Where | What it does |
|---|---|---|
| Database | Supabase free project | One Postgres with pgvector. Each service keeps its own schema (`identity`, `profile`, `ingestion`, …). |
| API | Render free web service | All ten Spring Boot services and the gateway in one Java process (`jobradar-lite`), on one public HTTPS address. |
| Source refresh | GitHub Actions, every hour | The same process in refresh mode: fetches every source that is due, lets matching and alerts catch up, and exits. |
| Website | GitHub Pages | The React site, pointed at the Render address. |

The full microservice setup (Kafka, one container per service) is still in `deploy/` for a host
with more memory; see [19](19-oracle-free-deploy.md) and [11](11-ci-cd.md).

## Limits checked on 2026-12-16

- **Render free:** 512 MB of memory and 0.1 CPU. The service sleeps after 15 minutes with no
  requests; the next visitor wakes it. 750 free hours a month, which covers one service all month.
  The database keeps it awake: each refresh pass schedules a pg_cron job in Supabase
  (`deploy/free/keep-awake.sql`) that asks its health endpoint every 10 minutes through pg_net.
  GitHub's own `keep-awake.yml` does the same but GitHub skips most of its 10-minute runs. To let
  the service sleep again, run `select cron.unschedule('jobradar-keep-awake');` in Supabase's SQL
  editor and drop the step from `refresh.yml`.
- **Supabase free:** 500 MB of database, 60 database connections. The project pauses after a week
  with no activity; the hourly refresh is regular activity, so it stays awake.
  To stay well inside 500 MB, each refresh ends with `deploy/free/housekeeping.sql`, whose first lines list
  what goes and when: delivered events, verdicts nobody sees, and postings closed for 14 days that no user
  touched. Accounts, CVs, applications and saved jobs are never deleted. `compact.sql` then gives back the
  empty pages of small tables, and `backlog.sql`, before the pass, keeps a pile of undelivered events from
  being read again in full each time.
- **What the database sends counts too:** 5 GB a month on the free plan, everything the pooler returns to a
  client included. `traffic.sql` and `storage.sql` print where it goes after every pass, and who
  holds the connections: `serve` is the website's API, `refresh` the refresh job, `other` Supabase.
- **GitHub Actions:** a scheduled run can start some minutes late, GitHub skips many of them (on
  Dec 18 the hourly schedule started 2 passes in 11 hours), and it turns a schedule off after 60 days
  with no activity in the repository. So each pass starts the next one itself: its "Start the next
  pass" job waits until an hour after the pass began, or 2 minutes when the pass stopped at its time
  budget with work left (at most 6 in a row), then starts a manual run. The schedule stays as a backup
  that restarts the chain. To stop the chain, cancel the waiting "Start the next pass" job and disable
  the workflow in the Actions tab.

## How one process fits in 512 MB

`services/lite` starts each service as its own Spring application context in one JVM. They share
the loaded classes, talk over HTTP on `127.0.0.1` as before, and pass events through an in-process
bus (`LocalEventBus` in the starter) instead of Kafka. The Spring Modulith outbox is unchanged: an
event that a listener fails on stays incomplete in `event_publication` and is delivered again after a
restart, so no event is lost when Render puts the service to sleep.

Two limits keep a backlog of events from filling the memory:

- **Only the refresh job picks up old events, a few at a time.** Once its services have started, the
  refresh job (`JOBRADAR_MODE=refresh`) sends events left incomplete by earlier runs again in the
  background (`CatchUp` in `services/lite`): ingestion's first, so waiting postings reach matching
  before anything else, at most `LITE_CATCH_UP_PER_SERVICE` per service per pass, the next one only
  when the bus has room. A pass that leaves some over starts the next pass two minutes later. The
  website's API on Render never picks them up; it only delivers what it publishes itself. On
  2026-12-17 the API woke up while a refresh was running, took on that run's 1,589 waiting postings
  at once and was stopped by Render at 512 MB. Until 2026-12-18 the refresh job sent every old event
  again while each service started, marking each one in the database first: with about 8,000 waiting,
  ingestion and matching took 10 to 15 minutes to start, every pass hit its 20-minute limit before
  matching handled a new posting, and the backlog grew with each pass.
- **At most two deliveries run at once** (`-Djobradar.events.local.concurrency`, 2 by default),
  which matches the two database connections each service keeps. Without this limit every
  waiting event ran on its own thread, nearly all of them timed out waiting for a connection, and
  matching never caught up.

Two rules keep a refresh short:

- **Source runs store one posting at a time between them** (`jobradar.ingestion.concurrent-stores`,
  the pool size less one), so one of ingestion's two connections stays free for everything else. On
  2026-12-25, when every posting was stored once more after an upgrade, ten runs kept both connections
  busy, other callers timed out after 30 seconds and five events failed.
- **An event that failed doesn't hold the pass.** Once no source is going and the bus is idle, the
  refresh sends what is still undelivered once more; what fails again waits for the next hourly pass.
  Until then, one failed event made a finished pass wait for its whole 12 minutes and start another
  two minutes later.

Measured in a container limited to 512 MB and 1 CPU, against Postgres 17 with pgvector:

| Build | Memory after start | Under load (800 requests, 8 at a time) |
|---|---|---|
| Plain JVM | about 455 MB | about 470 MB |
| With the class-data archive (the published image) | about 400 MB | about 420 MB |

`images.yml` builds the image from `services/lite/Dockerfile`, starts it once against a scratch
Postgres with `LITE_TRAIN=1` to record a class-data archive, and pushes that container as
`ghcr.io/seif242004/jobradar/jobradar-lite`.

**Waking up takes minutes.** On a tenth of a CPU, starting ten Spring applications takes about 6 to
8 minutes in a container held to 0.1 CPU (about 40 seconds on one full CPU). While it starts, the
process answers every request with a 503 marked `X-JobRadar-Starting`. The site waits through those
answers and shows one line, "Starting the server", instead of errors (`frontend/src/lib/http/wake.ts`).

## Setup

### 1. Supabase

1. Create a free project at supabase.com and keep the database password somewhere safe.
2. Open **Connect**, choose **Session pooler**, and copy the URI. It ends in `:5432/postgres` and
   its user looks like `postgres.<project-ref>`. Put the password in place of `[YOUR-PASSWORD]`.
   Not the direct connection (IPv6 only) and not the transaction pooler (port 6543, which breaks
   the migrations' locks).
3. In GitHub: **Settings > Secrets and variables > Actions > New repository secret**, name
   `SUPABASE_DB_URL`, value the URI.
4. In Supabase: **Database > Settings > Connection pooling**, set **Pool size** to **30**.
   Each service opens at most 2 connections (Flyway needs both while it migrates). The API lets idle
   ones go after a minute; a refresh keeps one per service until it ends, so it doesn't pay for a new
   TLS handshake every half minute, and lets the second go after 20 idle seconds. The default of 15
   is too small while both start at once.

### 2. Render

1. Sign up at render.com (GitHub sign-in works). Stop if it asks for a card: the free plan needs none.
2. **New > Web Service > Existing image**, image
   `ghcr.io/seif242004/jobradar/jobradar-lite:latest`. The image is public, so no credentials.
3. Instance type **Free**, and the region closest to your Supabase project (Frankfurt for an EU one).
4. Environment variables:
   - `DATABASE_URL`: the same Supabase session pooler URI
   - `FRONTEND_ORIGIN`: `https://seif242004.github.io`
   - `NVIDIA_API_KEY` (or another AI key from step 4): **the key set as a GitHub secret does not reach
     Render.** The secret serves the hourly refresh; tailoring a CV, rewording a line, cold e-mails and
     the Copilot run here and need it here too.
5. Health check path: `/actuator/health`. Create the service and copy its `onrender.com` address.

Render sets `PORT` itself. Render does not redeploy when a new image is pushed; use **Manual
Deploy > Deploy latest reference** after a release, or add the service's deploy hook as the
`RENDER_DEPLOY_HOOK` secret (not wired up yet).

### 3. The website

In GitHub: **Settings > Secrets and variables > Actions > Variables > New repository variable**,
name `API_BASE_URL`, value the Render address followed by `/api`, for example
`https://jobradar-lite.onrender.com/api`. Then run the **Pages** workflow once. While the variable
is empty, the site keeps running its built-in demo data.

When visitors' providers cannot reach Render's address, as in Egypt since 29 December 2026, the site can make
its calls through a free Cloudflare Worker instead: see [deploy/cloudflare](../../deploy/cloudflare/README.md).
The variable `API_PROXY_URL` names it and only the website uses it; keep `API_BASE_URL` as it is.

### 4. Optional keys

Add any of these as repository secrets for the refresh job, and as Render environment variables for
the API. Without them the app uses its built-in fallbacks.

| Name | What it adds |
|---|---|
| `JSEARCH_API_KEY` | LinkedIn, Indeed and Glassdoor jobs through JSearch (refresh job only) |
| `GEMINI_API_KEY`, `GROQ_API_KEY`, `NVIDIA_API_KEY`, `OPENROUTER_API_KEY`, … | Real LLM answers for the agent, tailoring and embeddings (see [08](08-ai-agent.md)). The Copilot needs at least one: without a key it says that no AI model is connected. The refresh log's `status AI` lines show which model answered: `mock` for `tailor-plan` means that Render has no key. A Gemini key from Google AI Studio is free and needs no billing account. |
| `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY`, `VAPID_SUBJECT` | Push alerts on phones and browsers for new strong matches (see [Phone alerts](#phone-alerts)). Set all three in both places, with the same values. |
| `FRONTEND_URL` | Render only: `https://seif242004.github.io/JobRadar`, so a tapped alert opens the job on the website. The refresh job sets it by itself. |
| `JOBRADAR_SECRET` | Root for the internal service secrets. By default it is derived from the database password, so Render and the refresh job agree without it. Set the same value in both places if you set it. |
| `JOBRADAR_OWNS_SIGNING_KEYS` | Leave unset. Only the serving deployment creates and rotates the JWT signing keys; the refresh job never does, and the CI start-up check sets it to `false`, so neither replaces the key behind everyone's session. |

## Phone alerts

The refresh job scores new postings every hour. A new match at or above the fit you choose in
**Settings > Alerts** (85 by default) is pushed to every device where you turned notifications on,
once per job, while the posting is under three days old and at most as many a day as you allow.

1. Make a key pair once, on your own computer (needs Node.js):
   `npx web-push generate-vapid-keys`. Keep the private key to yourself: it goes only into the
   two places below, never into the repository or a chat.
2. In GitHub: **Settings > Secrets and variables > Actions > New repository secret**, three times:
   `VAPID_PUBLIC_KEY` (the public key), `VAPID_PRIVATE_KEY` (the private key) and `VAPID_SUBJECT`
   (`https://seif242004.github.io/JobRadar/`, or `mailto:` and your email).
3. In Render: **Environment**, add the same three plus `FRONTEND_URL` =
   `https://seif242004.github.io/JobRadar`, then **Manual Deploy > Deploy latest reference**.
4. On an iPhone (iOS 16.4 or newer): open the website in Safari, tap **Share > Add to Home
   Screen**, open JobRadar from the Home Screen, sign in, then **Settings > Turn on browser
   notifications** and allow. Apple only offers push to Home Screen web apps. On Android or a
   computer, the same button works straight from the browser.
5. **Send test** next to the new Web Push channel checks the whole path.

If you change the keys later, every device has to turn notifications on again.

## Settings the process reads

| Variable | Default | Meaning |
|---|---|---|
| `DATABASE_URL` or `SUPABASE_DB_URL` | none | A `postgresql://user:password@host:port/db` URI |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | none | The same as a JDBC URL and separate credentials, instead of a URI |
| `PORT` | 8080 | The public port (the gateway) |
| `JOBRADAR_MODE` | `serve` | `refresh` runs one ingestion pass and exits |
| `LITE_DB_POOL_SIZE` | 2 | Database connections per service (2 at least) |
| `LITE_REFRESH_BUDGET` | `PT12M` | The longest a refresh run waits for the pipeline to go quiet |
| `LITE_CATCH_UP_PER_SERVICE` | `400` | Older undelivered events each service sends again per refresh pass |
| `LITE_HEAP` | `180m` | Maximum heap (`run.sh`) |
| `CLOUDFLARE_ROUTE_KEY` | none | The same value as `ROUTE_KEY` in the Cloudflare Worker, 24 characters or more: sign-in limits then count per visitor on that route too ([deploy/cloudflare](../../deploy/cloudflare/README.md)) |
| `JOBRADAR_INVITE_CODES` | none | Shared sign-up codes, comma-separated, each usable any number of times. Sign-up needs one of these or a one-time invite from an admin. |
| `JOBRADAR_ADMIN_EMAIL` | none | At startup the existing account with this email becomes an admin, who can create and revoke one-time invite codes at `/admin/invites` in the app. |
| `JOBRADAR_OPEN_REGISTRATION` | `false` | `true` lets anyone create an account without a code. |

## Checks

- Every pull request that touches `services/lite`, the starter or `refresh.yml` runs **Refresh
  sources > Database check and start-up**: it connects to Supabase and prints the read-only
  reports, then starts that branch's image under 512 MB against a throwaway database, so an unmerged
  migration never touches the live one, and checks health through the gateway.
- **Actions > Refresh sources > Run workflow** with mode `check` tests the connection alone; each
  run's log shows the database size against the 500 MB limit.
