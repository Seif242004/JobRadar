# Connector fixtures

Real responses recorded on 2026-11-10 and 2026-11-11 from the public endpoints below. Tests read these files and
never touch the network.

| File | Request |
| --- | --- |
| `greenhouse/gitlab.json`, `greenhouse/canonical.json` | `GET https://boards-api.greenhouse.io/v1/boards/{token}/jobs?content=true` |
| `greenhouse/unknown-board-404.json` | same, for a board token that does not exist (HTTP 404) |
| `lever/bosta.json`, `lever/leverdemo.json` | `GET https://api.lever.co/v0/postings/{token}?mode=json` |
| `lever/unknown-board-404.json` | same, for a board token that does not exist (HTTP 404) |
| `workable/search-egypt.json` | `GET https://jobs.workable.com/api/v1/jobs?location=Egypt` |
| `workable/rate-limit-429.json` | same endpoint, body of the HTTP 429 answer (`Retry-After: 80921`) |
| `amazon/search-egypt.json` | `GET https://www.amazon.jobs/en/search.json?normalized_country_code[]=EGY&result_limit=100&sort=recent`, recorded 2026-12-25; 4 of 72 jobs and the fields the connector reads kept |
| `remotive/remote-jobs.json` | `GET https://remotive.com/api/remote-jobs` |
| `workable/board-foodics.json` | `GET https://apply.workable.com/api/v1/widget/accounts/foodics?details=true`, recorded 2026-11-11; 4 of 31 entries kept (one posting listed per city, one remote) |
| `workable/board-moneyfellows-empty.json` | same endpoint for `moneyfellows`, recorded 2026-11-11; the board had no open jobs |

The only edit: the `jobs` array (the top-level array for Lever) is cut down to a few entries to
keep the repository small. Every remaining entry is byte-for-byte what the source returned apart
from JSON re-indentation. `remotive/remote-jobs.json` is complete.

### Arbeitnow (`arbeitnow/*.json`) — hand-written in the recorded shape

Written on 2026-12-18 from `GET https://www.arbeitnow.com/api/job-board-api` as read in a browser: the
`data` array with `slug`, `company_name`, `title`, `description` (HTML), `remote`, `url`, `tags`,
`job_types`, `location` and `created_at`, and `links.next` (null on the last page). The first two jobs
of `page-1.json` are real entries with their descriptions shortened; the working-student and
internship jobs are invented to pin the keyword filter and the job-type labels.

### Jobicy (`jobicy/*.json`) and Remote OK (`remoteok/api.json`) — hand-written in the recorded shape

Written on 2026-12-18 from `GET https://jobicy.com/api/jobs?count=2&geo=emea&industry=engineering` and
`GET https://remoteok.com/api` as read in a browser. Jobicy: the page fields and each job's `id`, `url`,
`jobTitle`, `companyName`, `jobType`, `jobGeo`, `jobLevel`, `jobDescription` (HTML), `pubDate` and the
optional salary fields; the GitLab job is a real entry with its description shortened, the others are
invented to pin the region filter and the de-duplication across requests. Remote OK: the legal notice
first, then jobs with `id`, `epoch`, `company`, `position`, `tags`, `description` (HTML), `location`,
`salary_min`/`salary_max` and `url`; the Red Hat job is real and shortened, the others are invented. The
first invented job keeps the feed's two quirks: text encoded twice (`â\u0080\u0099`) and the trailing
"Please mention the word" line.

### Gmail alert emails (`gmail/*.eml`) — synthetic, unverified against real mail

No real Wuzzuf, Bayt or LinkedIn job-alert email could be obtained: none is published, and the
owner has none to hand. These four files are **hand-written**, each marked with an
`X-JobRadar-Fixture: synthetic` header:

| File | Written from |
| --- | --- |
| `linkedin-alert.eml` | A public write-up that describes LinkedIn alerts as multipart mail listing each job in plain text and in HTML, with `comm/jobs/view/{id}` links carrying tracking parameters (plus the `currentJobId` form). The title / company / location layout is a guess. |
| `wuzzuf-alert.eml` | The shape of Wuzzuf job URLs (`wuzzuf.net/jobs/p/{id}-{slug}`). The card layout, the "Company - Location" line and the tracker link are guesses. |
| `bayt-alert.eml` | A public test of another project that models Bayt links as `bayt.com/en/{country}/jobs/{slug}-{id}/` wrapped in a click tracker, with "Title - Company - Location" link text. That test is itself synthetic. |
| `newsletter-no-jobs.eml` | A non-alert email with a broken HTML part, to pin tolerance. |

The parsers therefore rely on what any alert must contain (a job link, its text, the next short
lines) and skip anything they cannot read. Replace these files with real emails (Gmail: *Show
original*, then remove personal details) to verify the layouts.

### Real alert emails (`gmail/*-real.eml`)

Recorded on 2026-11-11 from a real mailbox (Gmail "Show original"), then sanitised: addresses, the
recipient's name, recruiter names, tracking tokens and query strings are replaced or removed, and
inline CSS is dropped. Job titles, companies, locations and link paths are unchanged.

| File | What it is |
| --- | --- |
| `linkedin-real.eml` | LinkedIn job alert, plain-text part only (the HTML part is about 100 KB of markup and is not kept). Four jobs; two share a title but are different jobs. Links are `linkedin.com/comm/jobs/view/{id}/`. |
| `wuzzuf-real.eml` | Wuzzuf "recommended jobs" email, HTML. Links are wrapped in an AWS SES click tracker that carries the destination in the **path** (`awstrack.me/L0/{percent-encoded url}/1/{token}`); the company line is "Company - City, Country - Posted N days ago". Shortened to one job. |

No Bayt alert email was found in the mailbox, so `bayt-alert.eml` above is still synthetic.

`gmail/linkedin-html-real.eml`: the HTML part of a real LinkedIn alert (same mailbox and sanitising as the
other `*-real.eml` files), cut to the first four jobs. Each card is a title link followed by
"Company &middot; Location" and a badge such as "Easy Apply" or "Actively recruiting".

### Board feeds written from the public API docs (`smartrecruiters/`, `recruitee/`, `breezy/`, `personio/`) — synthetic

The test sandbox cannot reach these hosts, so these files are **hand-written** to the field names
each vendor documents for its public, unauthenticated feed. Company names and IDs are made up.
Replace them with recorded answers once a run against a real board has been made.

| File | Request it stands for |
| --- | --- |
| `smartrecruiters/postings-page.json` | `GET https://api.smartrecruiters.com/v1/companies/{company}/postings?limit=100&offset=0` |
| `smartrecruiters/posting-detail.json` | `GET https://api.smartrecruiters.com/v1/companies/{company}/postings/{id}` |
| `recruitee/offers.json` | `GET https://{company}.recruitee.com/api/offers/` |
| `breezy/board.json` | `GET https://{company}.breezy.hr/json` |
| `personio/feed.xml` | `GET https://{company}.jobs.personio.de/xml` |

### Public board pages and JSearch (`wuzzuf/`, `jsearch/`) — synthetic

Hand-written to the shape of Wuzzuf's public listing and job pages (JSON-LD `JobPosting`), its job
sitemap, a generic human-check page, and a JSearch `/search` answer. Employers and IDs are made up.

| File | Stands for |
| --- | --- |
| `wuzzuf/listing.html` | A public category listing page |
| `wuzzuf/job.html` | One job page with JSON-LD |
| `wuzzuf/sitemap.xml` | A job sitemap with `lastmod` dates |
| `wuzzuf/challenge.html` | A human-check page the connector must stop on |
| `jsearch/search.json` | old `GET /search` shape (data is the job list); still parsed |
| `jsearch/search-v2.json`, `search-v2-page1.json`, `search-v2-page2.json` | `GET https://jsearch.p.rapidapi.com/search-v2?...` (data.jobs and data.cursor) |
