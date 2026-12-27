# 18 · Where jobs come from

JobRadar v2 finds jobs without reading anyone's mailbox. Every source below is a `SourceConnector`
in `ingestion-service`; each run is rate-limited per host, checks `robots.txt` before every page,
and records its outcome so the Sources page can show which ones are healthy.

| Source | How it reads | On by default | Needs |
| --- | --- | --- | --- |
| Company career boards (Greenhouse, Lever, Ashby, Workable, SmartRecruiters, Recruitee, Breezy, Personio) | The board's own public JSON or XML feed | Yes, for tracked companies | Nothing |
| Wuzzuf | Public listing page and the job sitemap, then each job's own page (JSON-LD `JobPosting`) | Yes | Nothing |
| Bayt | Public listing pages, then each job's own page | Yes | Nothing |
| Google for Jobs (covers LinkedIn, Indeed, Glassdoor and company sites) | JSearch API | Only once a key is set | Free `JSEARCH_API_KEY` |
| Remote boards (Remotive, Himalayas, Arbeitnow, Jobicy, Remote OK) | Their public APIs | Yes | Nothing |
| Share button and bookmarklet | You send JobRadar a link from any site, LinkedIn included | Always | Nothing |
| Gmail job alerts | One read-only label | No | Optional Google OAuth client |

## Rules every connector follows

These are enforced in code, not just written here.

- **Public pages only.** No sign-in to any job board, ever, with anyone's account.
- **`robots.txt` decides.** `RobotsCache` checks every URL, redirects included, against the
  `JobRadarBot` agent. An unreachable or 5xx `robots.txt` counts as "disallow" for 10 minutes.
- **Slow.** Wuzzuf and Bayt are read at 4 pages a minute and at most 25 job pages a run, every
  3 hours. A job page read in the last 24 hours is served from cache and not requested again.
- **Honest identity.** Requests carry `JobRadarBot/2.0 (+https://github.com/Seif242004/JobRadar)`.
  No browser impersonation, no fingerprint tricks.
- **Stop on a block, never work around it.** A `429` pauses the source for the time the site asks
  (`Retry-After`). A `403`, `503` or a human-check page (`SourceBlockedException`) pauses it for
  12 hours and marks it *Paused by the site* on the Sources page. There is no proxy rotation, no
  residential proxies and no CAPTCHA solving.
- **No cross-site redirects.** A job page that redirects off the site it was listed on is skipped.

## Tracking a company

Settings → Job sources → *Track a company* takes a careers page link. ingestion-service looks for the
ATS behind it, first in the link itself and then in the page's embeds and links (robots rules and the
blocked-sites list still apply). When it finds a Greenhouse, Lever, Ashby, Workable, SmartRecruiters,
Recruitee, Breezy or Personio board, it adds that board as a source that is read every 6 hours through
the ATS's public job API, and starts the first read at once. A board the server already reads is not
added twice. Pages with no known board get a clear answer, and single jobs from them can still be added
with *Add a job*. The server keeps at most 200 tracked companies (`POST /api/sources/track`).

## Adding a job yourself: share button, bookmarklet, paste

Every source misses some jobs, and LinkedIn can't be read at all. Three ways to add one in a few seconds:

- **Phone:** install JobRadar (Chrome on Android: menu → *Install app*; Safari on iPhone: Share →
  *Add to Home Screen*). On Android it then shows up in the share sheet of the LinkedIn, Wuzzuf and Bayt
  apps and of the browser. Sharing opens *Add a job* with the link filled in. iPhone does not let web
  apps join the share sheet, so there you copy the link and use the **+ Add a job** button.
- **Computer:** *Add a job* has a **Save to JobRadar** button to drag to the bookmarks bar. On a job page,
  click it. It reads only the page's address and title.
- **Paste:** for sites that forbid reading (LinkedIn, Indeed, Glassdoor), *Add a job* asks for the
  description text and keeps the link as the apply link. Nothing is fetched from those sites.

Under the hood all three call `POST /api/postings/manual`. A link JobRadar already holds is answered from
the catalog without a fetch.

## Seeing how each source is doing

Settings → Job sources lists every source with its health, worst first:

| Health | Meaning |
| --- | --- |
| Working | The last read finished without errors. |
| Partly working | The last read finished, but some pages failed. |
| Waiting for its first read | It runs on its next schedule. |
| Needs a free API key | Add the key (for example `JSEARCH_API_KEY`) to the server's `.env`. On the free deploy the hourly refresh holds the keys, so a source with a run in the last nine days counts as set up. |
| Slowing down | The site answered 429, so JobRadar backs off before it tries again. |
| Site said no | The site answered 403, 503 or a challenge page. JobRadar leaves it alone for 12 hours and does not try to get around it. |
| Failing | The last read failed for another reason. It retries on its schedule. |
| Paused / Off | An admin paused it, or the server settings turned it off. |

An admin can pause and resume a source from the same list (`PUT /api/sources/{key}/paused`). A pause
survives restarts; the `enabled` flag in `application.yml` still wins over it. `GET /api/sources/stats`
(admins) tells how many open jobs each source has, how many are new today and when a source last ran.

## Filtering what the sources find

Every posting, from any source, gets the same facets when matching-service indexes it
(`PostingFacets`): job kind (internship, working student, graduate program, part-time, full-time,
contract), level (student, entry, junior, mid, senior, lead), field, country, whether it is open to
students, and the pay when the posting publishes it. The title decides first, then the source's
own structured fields, then the text, so "Werkstudent", "Summer training" and "Graduate Programme"
are read correctly even when a board labels them full-time. The Matches page filters on all of them;
see [20-heuristic-evaluation.md](20-heuristic-evaluation.md#13-matches-filters-m5).

### The four fields

A person looks in one or more fields: tech, finance, business, and mechatronics and automation (`preferences.fields`).
No field means tech, which is what every account looked for before 2026-12-27, so nothing changes for an account until
its owner chooses. `CareerField` in matching-service reads the fields of a job from its title alone, because a
description names every department of the employer:

- A title can belong to several. "Embedded Software Engineer" is tech and mechatronics, "Business Analyst" tech and business.
- A programme that names no department ("Graduate Program 2027") is shown to everyone.
- Call-centre, cashier, real-estate sales, teaching and legal roles are shown to nobody.
- The field filter on the Matches page has *Finance* and *Mechatronics and automation* beside the tech fields.

The sources bring every field: the employers' own sites and the Egyptian Workable boards share one word list
(`&everyField` in `application.yml`), and three Workable searches ask for the titles most used in finance, business and
mechatronics. A CV suggests the field from its degree and skills (`CvPreferenceInference`), and `skills.txt` holds the
skills of all four for tailoring. Tested on the titles that these sources had open on 2026-12-27.

## Contact emails

Many Egyptian and Gulf postings, and many small companies' careers pages, ask for a CV by e-mail
instead of a form. Ingestion keeps every address a posting publishes for applicants
(`ContactEmails`): addresses in the text and in `mailto:` links that turning a page into text would
drop, with recruiting addresses (jobs@, careers@, hr@, talent@…) first and no-reply, support,
privacy, press and placeholder addresses left out, five at most. The posting page lists them under
"Contact by email", each opening the user's own mail app with the job title as the subject. When a
careers page has no job board JobRadar can read, Track a company still shows the addresses the page
lists, and a tracked company's row in Settings shows its careers e-mail. JobRadar never sends mail
by itself: the user writes and sends from their own mail app.

## Live check of every source

The `Sources` workflow (`.github/workflows/sources.yml`) is a **health check only**, not how often
JobRadar refreshes jobs (that is the next section). It sends one polite request to each seeded
source every morning and on demand, and writes the result to the run summary. It fails only when an
API changed shape, because that means a parser to fix; a site that is down or refuses is data. Run
it with "Also try candidate company boards" ticked to test new company tokens.

Result on 2026-12-16, from a GitHub Actions runner:

| Source | Result |
|---|---|
| Remotive, Himalayas (Egypt) | answering, 12 and 20 jobs on the first page |
| Workable search, Egypt and UAE | answering, 20 jobs each on the first page |
| Greenhouse: GitLab, Canonical | answering, 236 and 320 jobs |
| Lever: Bosta | answering, 65 jobs |
| Ashby: Thndr | answering, 17 jobs |
| Workable boards: Foodics, MoneyFellows | answering; Foodics 32 jobs, MoneyFellows none open that day |
| Wuzzuf, Bayt | refused with HTTP 403 (Bayt refuses even robots.txt) |
| JSearch (Google for Jobs) | not run: no key set on the repository |

Seven company boards were added from the candidate run, each of which answered with jobs: Careem,
Tamara and Robusta for Egypt and the Gulf, and N26, Celonis, HelloFresh and GetYourGuide, which post
many working-student and intern roles in Germany.

Seventeen more were added on 2026-12-18, taken from each board's own job pages that listed Cairo,
Egypt-based or remote MENA tech roles, or German working-student roles: Incorta (Cairo internships),
Klivvr, Yassir, Speechify, Decima International, Kyra, Chatbase, b_labs, Infomineo, PetroApp and Arpu
Telecommunication Services for Egypt; Procore Technologies and Bosch, both limited to their Egypt jobs;
and TeamViewer (Germany only), Raisin, IONOS and QuantCo for working-student roles. Two board options
make the large ones usable:

- `keywords` on any board source keeps only the titles that name one, for an employer that also hires
  drivers or sales people. (Boards on Greenhouse's EU instance need no option: the usual API serves them.)
- `country: eg` (any two-letter code) on a SmartRecruiters source keeps a worldwide employer's board
  to that country. These boards also refresh every 6 hours, since each run reads up to 60 job ads.

A second round the same day added five Cairo employers whose own board pages listed open Cairo or
Maadi roles: Sylndr (Lever, including software intern roles), Finaira and Integrant (Workable boards),
and Synapse Analytics and Si-Ware Systems (Recruitee, read through `https://{company}.recruitee.com/api/offers/`).
`wuzzuf:egypt-internships` reads Wuzzuf's public internship listings for software roles in Egypt under
the same rules as `wuzzuf:egypt-tech` (robots.txt first, 4 pages a minute, at most 15 job pages a run,
paused for 12 hours on a 403). The candidate check now also tries Recruitee boards.

Arbeitnow's free public API (no key) was added the same day as `arbeitnow:germany-tech`: jobs in
Germany and Europe, many of them working-student (Werkstudent) and internship roles. Most of that board
is not software work, so a job is kept only when a word of its title or tags starts with one of the
source's `keywords` (software, developer, data, werkstudent, praktik, …); one page an hour. German
labels such as Praktikum and Werkstudent are read as internship and part-time.

Two remote boards were added on 2026-12-18 for remote work open to Egypt, each read through its free public
API within its published terms:

- **Jobicy** (`jobicy:remote-tech`): `GET https://jobicy.com/api/jobs`, engineering and data-science jobs
  listed as open *Anywhere* or in *EMEA*, 50 per request. Jobicy's terms ask that it stays named as the
  source, that applicants go to the Jobicy job URL, and that a new pass starts at most once an hour, so the
  source runs hourly, the apply link is the Jobicy page and the description ends with "Source: Jobicy".
  Jobicy's EMEA list also holds jobs open to one European country only, so `places` keeps the ones whose
  stated region is worldwide, EMEA, MENA, the Middle East, Africa or Egypt.
- **Remote OK** (`remoteok:remote-tech`): `GET https://remoteok.com/api`, one feed of the newest remote jobs.
  Remote OK's terms, sent with every response, ask for a followed link back to the job's Remote OK page and
  the name Remote OK as the source, and no use of its logo. The apply link is the Remote OK page (the
  posting page's apply button carries no `nofollow`), the description ends with "Source: Remote OK", and no
  logo is stored. Most of the feed is US- or UK-only, so only software jobs (`keywords`) open worldwide or to
  the region (`places`) are kept; a job with no stated location counts as open. Read every 6 hours. The
  feed's per-reader "please mention the word" line is dropped, because its tag identifies the server that
  read the feed, not the user.

Added on 2026-12-25, after a check of about 300 company boards and a dozen other sources from a GitHub runner:

- **Workable, asked by role.** The search orders by its own relevance, so `location=Egypt` alone returned 5
  software roles in its first 40 jobs. `workable:egypt` now asks for *intern* and *junior* (about 60 early-career
  tech roles in Egypt that day) and `workable:egypt-tech` for *software*, *developer* and *AI engineer*.
  Workable refuses an address after about eight requests, so runs stay small and keep what they read before
  a refusal.
- **Himalayas without a key.** Its documentation says that every endpoint works without a key, so the source
  no longer waits for `HIMALAYAS_API_KEY`. Three views (newest, internships, entry level) found about 75 remote
  tech roles open to Egypt. Its terms are unchanged: apply through its link, name it as the source, pass the
  jobs on to nobody.
- **Amazon** (`amazon:egypt`): the careers site's own search, one request twice a day, tech titles only. It has
  no published API terms; `robots.txt` allows the address and is checked before every run, as for the public
  boards. `JOBRADAR_PUBLIC_BOARDS=false` turns it off with them.
- **VOIS and Capgemini** (`successfactors:vodafone`, `successfactors:capgemini`, added 2026-12-26): career sites
  on SAP SuccessFactors. Their `robots.txt` disallows the search feed but allows the sitemap and the job pages, so
  the sitemap picks the jobs in Egypt with a tech title below senior level (3 and 18 that day, one of them a VOIS
  student programme) and only those pages are read, twice a day. A new employer on the same system is one more
  entry in `application.yml`.
- **Switched off:** Robusta's Workable board and Sylndr's Lever board, which answer 404. Robusta's jobs still
  arrive through the Workable search.

Added on 2026-12-27:

- **Back on:** Raisin and IONOS (the usual Greenhouse API serves EU boards; the EU address in use since
  2026-12-19 never existed) and Ziina, which moved to Ashby.
- **Siemens** (`avature:siemens-egypt`): mostly Siemens EDA's software teams in New Cairo and their student
  programme. The career site runs on Avature. Its `robots.txt` allows the search and the job pages, whose
  addresses are only numbers, so the listing's link text picks the software jobs below senior level.
- **Six employers' own Workable boards:** Advansys, Sumerge, Nawy, Dsquares, BlueCloud and SSC HR Solutions, tech
  titles only. `workable:egypt-graduates` searches Workable for *fresh graduate* and *trainee* roles.
- **Closed by the company:** Robusta, Sylndr and MaxAB answer 404 (`offReason: closed`).

Beginner jobs for the fields other than tech, added on 2026-12-28:

- `workable:egypt-juniors` asks for *junior accountant* and *junior engineer*, which are too far down the general
  *junior* search to be reached.
- Himalayas: one source each for finance, business and mechatronics (`queries`, one search per job title), since the
  newest pages of the feed rarely show those roles.
- JSearch: beginner searches for the three fields, paid for by asking for student jobs a little less often.
- **Employers on SmartRecruiters:** Egis, Veolia, Turner & Townsend and Coface. SGS and NielsenIQ now bring in every
  field, not only tech. A job's text is asked for only once its title fits.

Employers' own career sites, added on 2026-12-27 after `probe_careers.py` looked at 246 employers in Egypt. A big
employer's site runs on one of a few hiring systems, so each system has one reader and an employer is one more entry
in `application.yml`:

| Hiring system | Read with | Employers |
| --- | --- | --- |
| Workday | `careers`: sitemap, then job pages | PwC (Cairo technology centre and its campus programme), Pfizer |
| SAP SuccessFactors | `successfactors`: sitemap or search page, then job pages | VOIS, Capgemini, EY, Atos, Aramex, CMA CGM, Standard Chartered, Boehringer Ingelheim, JTI, Juhayna |
| Avature | `avature`: search page, then job pages | Siemens, Deloitte |
| Phenom | `careers` with `country`: the search page carries the jobs of the first page | Mastercard, Cisco, HPE, BCG, GE HealthCare, ABB, P&G, DHL, GSK, Philip Morris, Thales, Baker Hughes, Roche, MSD, Mars |
| Oracle Recruiting | `oracle`: the site's own search and job details | Oracle, Honeywell, Emerson, Nokia, Dell, Expleo |
| Radancy | `careers`: search page, then job pages | L'Oréal, Unilever, Sanofi, AstraZeneca, Halliburton, Synopsys |
| M-Cloud | `mcloud`: the site's own search, one request | DXC |
| SmartRecruiters, Workable, Greenhouse | their public feeds | SAP, NielsenIQ, SGS, Mozn, Lucidya, CEQUENS, Jumia |
| Their own | `careers`: sitemap or list, then job pages | Ericsson, Luxoft, Delivery Hero (talabat), J&J, Link Development, Blink22, eSpace, Nagwa |

They share three settings. `titleWords` keeps the titles of a field and an early-career word, `skipWords` leaves out
senior ones before their page is read, and `maxJobsPerRun` caps a run; with `rotate: true` a longer list is read a part
at a time. Jobs published more than a year ago are not stored (`maxAgeDays`): no one can choose to see them. Each is read twice a day. A `429` stops the run and keeps what it gave.

`LiveSourcesTests` runs the real readers on the real sites, and no build runs it: start the **Sources** workflow with a
pattern of source keys, such as `careers:|oracle:`, after adding an employer.

`probe_boards.py` in `.github/scripts` is that check of company boards; the Sources workflow runs it when asked.

Looked at and left out:

| Source | Why |
| --- | --- |
| We Work Remotely | Its API terms forbid saving or storing its data, and JobRadar keeps postings. |
| Working Nomads | Its JSON feed publishes no terms of use, so there is nothing to stay within. |
| Forasna | Wuzzuf's sister site for non-office jobs; it refuses cloud servers the same way and adds no software roles. |
| Valeo, Intel, Cadence, Analog Devices, Red Hat, Broadcom, LSEG, Rockwell, KONE, Samsung | The job list that their Workday sites publish names none in Egypt; for most it stops at 100 jobs. |
| NXP, Marvell, Accenture | Their Workday sites answered with an error or asked to wait (2026-12-27). |
| The Muse | Its terms forbid bots and copying, though it lists Siemens and IBM jobs in Cairo. |
| 4dayweek.io, workingstudentjobs.de | Their API terms rule out filling another job board. |
| RemoteJobs.org | It marks jobs "Anywhere in the World" that are open to one country only. |
| Jobgether | Its API returns no job text, so nothing can be matched. |
| Microsoft, Nvidia, Qualcomm, Infineon, HP, Bayer, Coca-Cola HBC | Their `robots.txt` disallows the job search. |
| IBM | Its career site answers with a check for people. |
| Apple | Its career site lists no jobs in Egypt (2026-12-27). |
| Novartis, Nestlé, TCS, Infosys, Kyndryl, IQVIA, Alshaya | Their sites refuse a cloud server (HTTP 403). |
| KPMG, Orange, CIB, Banque Misr, NBE, Orascom, Elsewedy and most Egyptian employers' own sites | No list of open jobs that can be read without signing in. |
| Teleperformance, Concentrix, Foundever, TTEC, Sutherland, Accor | Call-centre and hotel jobs. |
| The Muse | Its public API answers 404. |
| Simplify's internship lists on GitHub | 36,000 rows and 25 MB a read, made for students in the US. |
| Supabase, Alan, ClickHouse, Metabase and other remote employers' boards | Their remote roles are for Europe or senior, none for a junior in Egypt. |
| LinkedIn | Its terms forbid automated reading. Its jobs still arrive through Google for Jobs (JSearch) and the share button. |
| Paymob, Breadfast, Rabbit | No public job board that JobRadar can read: Breadfast lists its jobs only on LinkedIn, Rabbit on its own site, and Paymob through an investor's job portal. Their jobs reach JobRadar through Wuzzuf, Bayt and Google for Jobs. |

Most Egyptian companies on Workable need no seed of their own: the two `workable:egypt` searches cover every
Workable board. A company's own board is still the only complete list of its jobs.

A token that stops answering fails only its own source, and its run shows in the refresh log
("Source ... run failed"), so a dead board is easy to spot and remove.

**Wuzzuf and Bayt from a cloud server.** Both sites turn away requests from data-centre addresses
such as GitHub's runners. JobRadar does not try to get round that: no proxies, no browser
disguises. When the connector meets a refusal it pauses that source for 12 hours and the Sources
panel in Settings says so. From a home connection or some cloud hosts they may answer, so they stay
on. Either way, jobs from these two sites still reach JobRadar in two ways that always work:
Google for Jobs (JSearch lists Wuzzuf, Bayt and LinkedIn postings) and the share button or paste
in Add a job.

**Student searches.** Two JSearch queries look only for internships and part-time roles
(`employment_types=INTERN,PARTTIME`): software, data or AI internships in Egypt, and working-student
software roles in Germany. They run most often of the eight JSearch queries (see the budget below).

## How often sources refresh

Postings older than a day get few reads, so in production (the Oracle VM sets
`INGESTION_SCHEDULING_ENABLED=true`) every source refreshes at least every two hours:

| Sources | Every | Why |
|---|---|---|
| Company boards (Greenhouse, Lever, Ashby, Workable boards), Arbeitnow | 1 hour | public APIs with no stated limit; one request each |
| SmartRecruiters boards | 6 hours | one list request plus up to 60 job-ad requests a run |
| Himalayas (newest), Wuzzuf, Bayt | 2 hours | busier search pages; Wuzzuf and Bayt at 4 pages a minute at most |
| Workable Egypt, early career | 3 hours | six requests a run; Workable refuses more than about eight |
| Workable Egypt tech and UAE, Himalayas internships and entry level | 6 hours | few new jobs a day |
| Amazon Egypt | 12 hours | one request |
| Employers' own career sites | 12 hours | a search page or sitemap and up to 30 job pages, 10 to 15 a minute for each site |
| Gmail job alerts | 5 minutes | your own mailbox |
| Remotive | 6 hours | its terms allow 4 requests a day |
| JSearch (Google for Jobs) | 12 hours to 4 days | free plan: 200 requests a month, see below |

Nothing gets throttled at these rates: each source makes one to three requests a run, a per-host
rate limiter spaces requests, and a source that answers HTTP 429 or a human check is paused (12
hours for the public boards) instead of retried. Each hourly source also waits a fixed extra share
of its interval (up to 10%, from its key), so twenty hourly boards spread over the hour instead of
calling out in the same 30-second tick.

**JSearch budget.** The eight JSearch queries share `budgetPerMonth: 190` (`JSEARCH_MONTHLY_BUDGET`)
in any rolling 30 days; the scheduler skips a run that would go past it, so the free 200 can never
be exceeded. Their schedules add up to about 170 a month, with beginner jobs
first:

| Query | Every | Requests in 30 days |
|---|---|---|
| Software, data or AI internships, Egypt | 12 hours | 60 |
| Working student software, Germany | 1 day | 30 |
| Junior accountant, finance trainee or audit associate, Egypt | 36 hours | 20 |
| Junior mechanical, electrical or mechatronics engineer, Egypt | 36 hours | 20 |
| Software engineer, Egypt | 2 days | 15 |
| Marketing or HR intern, junior buyer, Egypt | 3 days | 10 |
| Data or ML engineer, Egypt | 4 days | 7.5 |
| Remote backend, Middle East | 4 days | 7.5 |
| **Total** | | **170** |

JSearch searches look back a week (`datePosted: week`), so a query every day or two misses nothing.

## Keeping the list clean

- **One posting, one card.** The same job found on LinkedIn (through JSearch), Wuzzuf and the
  company's own board is stored once. Two postings match when their apply link is the same after
  tracking parameters are removed (`utm_*`, `gh_src`, `lever-source`, `trk`, `fbclid` and the like),
  or when the company, the title and the city agree within 14 days. The city is compared by its
  first real part, so "Cairo", "Cairo, Cairo Governorate, Egypt", "Greater Cairo Area" and
  "القاهرة، مصر" all count as Cairo, while "Giza" and "Alexandria" stay separate.
- **Closed when it is gone.** A company board lists every open job, so a job missing from two runs
  in a row is closed. A posting past its stated deadline is closed within 15 minutes. Search pages
  (Wuzzuf, Bayt, JSearch) never list everything, so a posting none of them has shown for 30 days
  (`INGESTION_RULES_STALE_AFTER`) is closed as stale. Jobs you added yourself are never closed this
  way.
- **Closed when its apply page closes.** For every source that is not a company board (JSearch,
  Wuzzuf, Bayt, the remote boards, alert emails), the apply link is looked at about every 3 days, 40
  links per 15-minute sweep while the dispatcher runs. A page counts as closed when it answers 404 or
  410, when Greenhouse sends the link back with `error=true`, when its JobPosting data ended more than
  a day ago, or when the top of the page says so in plain words ("no longer accepting applications",
  "this job has expired", "this position has been filled", and their German forms). Words inside
  scripts never count. The job is hidden (closed as `link-closed`) only after two checks in a row, at
  least 6 hours apart, find it closed. The check follows the same rules as everything else here:
  robots.txt first, every redirect vetted, never LinkedIn, Indeed or Glassdoor, 6 requests a minute
  per site, and a 403, 429, 5xx or timeout changes nothing. `INGESTION_LINK_CHECK_ENABLED=false`
  turns it off.

## Risk note

Reading a public page that `robots.txt` allows is low risk, but it is not the same as permission.

- **Wuzzuf.** `robots.txt` allows job pages and blocks search (`?q=`) and filter URLs, which
  JobRadar never requests. Its user agreement allows personal, non-commercial use. Keep the
  instance personal, or ask Wuzzuf for a partnership before offering it to the public.
- **Bayt.** Its `robots.txt` and terms could not be read from the build sandbox; the connector
  checks `robots.txt` live before every page. JobRadar reads only listing and job pages, slowly,
  and stops on the first block. Read Bayt's terms before offering the instance to other people;
  the safest setting for a public instance is `JOBRADAR_PUBLIC_BOARDS=false` plus the Google for Jobs source, which already
  surfaces many Bayt postings.
- **LinkedIn.** Not read directly, at all. Its `robots.txt` disallows everything for unnamed bots,
  and its terms forbid scraping (the *hiQ v. LinkedIn* case ended in hiQ's loss on the user
  agreement). LinkedIn postings arrive through Google for Jobs, and any single posting through the
  share button, which reads only what the page shows a logged-out visitor.
- **Turning it off.** `JOBRADAR_PUBLIC_BOARDS=false` disables Wuzzuf and Bayt together. Each source
  can also be switched off on the Sources page.

Open-source projects such as JobSpy reach LinkedIn and Indeed through guest endpoints and rotating
proxies. JobRadar takes their parsing and pagination ideas but not the proxy rotation, which exists
to get around the sites' own limits.

## Getting a free JSearch key (5 minutes, no card)

JSearch returns Google for Jobs results, so one key adds LinkedIn, Indeed, Glassdoor, Bayt and
company-site postings in Egypt and the Gulf. The free plan allows 200 requests a month; the eight
default searches use about 170 (see *JSearch budget* above). JobRadar calls it through RapidAPI
(`X-RapidAPI-Key`). OpenWeb Ninja, who run JSearch, also sell keys on their own portal, but those use
another header and are not wired in.

1. Sign in to RapidAPI (rapidapi.com) with GitHub or Google.
2. Search for **JSearch** by OpenWeb Ninja, open **Pricing** and subscribe to **Basic**, the $0
   plan. If any step asks for a card, stop: that is a paid plan.
3. Open the API's **Playground** (or *Endpoints*) tab and copy the `X-RapidAPI-Key` shown there.
   Treat it like a password: never paste it in a chat, an issue or a commit.
4. Put it where the backend runs:
   - **Oracle VM:** the `JSEARCH_API_KEY=` line of the cloud-init settings when you create the VM
     ([19](19-oracle-free-deploy.md)), or later in `/opt/jobradar/.env`.
   - **Locally:** `JSEARCH_API_KEY` in `.env`, which git ignores.
5. Optional check without a VM: add it as the repository secret `JSEARCH_API_KEY` (*Settings →
   Secrets and variables → Actions → New repository secret*), then run the **Sources** workflow with
   **Test the JSearch key** ticked. It makes one request and reports whether the key works.

Leave the key empty and the JSearch sources are skipped; every other source still runs. The live
demo on GitHub Pages uses sample data, so a key changes nothing there.

## Adding a source

Implement `SourceConnector`, register it in `ConnectorConfiguration`, and seed it in
`application.yml`. For a site that only offers HTML, configure a `PublicBoardConnector` with
`listingUrls` or `sitemapUrl`, a `jobUrlPattern` and an `idPattern`; it brings the robots check,
the rate limit, the cache and the block handling with it. Tests use the synthetic fixtures under
`src/test/resources/fixtures`, never live requests.
