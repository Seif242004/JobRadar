# 20 · Heuristic evaluation (Nielsen's 10)

A walk through every page and flow of the web app against Jakob Nielsen's ten usability
heuristics. Each issue has a severity on Nielsen's 0–4 scale, the fix, and what it was like before
and after. Issues that need bigger features are tracked in the milestone that builds them.

**Severity scale:** 0 not a problem · 1 cosmetic · 2 minor · 3 major · 4 must fix before release.

**How it was done:** the evaluation reads the code and the copy of each screen (`frontend/src`)
and drives the flows in the jsdom page tests (`src/test/pages.test.tsx`), on desktop and phone
widths. There is no headless browser in the build environment, so visual checks were done from
the Tailwind classes and breakpoints rather than screenshots.

## Pages and flows covered

Sign in, create account, onboarding (CV, header, preferences, tracks), Radar, Matches, posting
detail, Add a job (share target, paste, bookmarklet), CV studio (bullets, drafts, base CVs,
suggestions, versions), Applications (review queue, tracker, follow-ups, stats), Copilot,
Notifications, Settings (account, preferences, Gmail, channels, alerts, usage, job sources,
appearance, delete account), the app shell (rail, bottom bar, header) and error and empty states.

## Findings

| # | Heuristic | Where | Issue | Sev | Status |
|---|---|---|---|---|---|
| 1 | 3 User control and freedom | CV studio drafts, Copilot list, Settings channels | Discard, delete conversation and remove channel acted at once with no way back | 3 | Fixed |
| 2 | 1 Visibility of system status | Header on phones | The demo-mode notice was `hidden sm:block`, so phone visitors never learned the data was sample data | 3 | Fixed |
| 3 | 1 Visibility of system status | Whole app | Going offline gave no sign; requests just failed one by one | 2 | Fixed |
| 4 | 1 Visibility of system status | Browser tab | Every page was titled "JobRadar", so tabs, history and the app switcher could not tell pages apart | 2 | Fixed |
| 5 | 2 Match with the real world | Score breakdown, bands | "CV similarity", "Learned ranker", "AI rerank" and "Backlog" are system words | 3 | Fixed |
| 6 | 6 Recognition over recall | Settings on phones | Nine sections, and the jump list was desktop-only, so phones were a blind scroll | 2 | Fixed |
| 7 | 7 Flexibility and efficiency | Whole app | No keyboard shortcuts for frequent moves | 1 | Fixed |
| 8 | 10 Help and documentation | Whole app | No help page; nothing explained the daily loop or the score | 3 | Fixed |
| 9 | 5 Error prevention / 9 Recover from errors | Sign in, create account | Passwords could not be shown, so a typo meant a failed sign-in with no clue why | 2 | Fixed |
| 10 | 7 Flexibility / first impression | Sign in in demo mode | Visitors from a CV link had to read a hint and type credentials | 3 | Fixed |
| 11 | 4 Consistency and standards | Copilot list on phones | The delete button only appeared on hover, which phones do not have | 2 | Fixed |
| 12 | 4 Consistency | Header | "Add a job" used `text-accent` for its active state while the rest of the app uses `text-accent-strong` | 1 | Fixed |
| 13 | 6 Recognition over recall | Matches | The only filter is the track; place, remote, job type, level, date and salary must be remembered and scanned for | 4 | Fixed (M5) |
| 14 | 8 Aesthetic and minimalist design | First visit | A signed-out visitor lands on a bare sign-in form with no picture of what the app does | 3 | Fixed (M6) |
| 15 | 10 Help / 6 Recognition | First run after onboarding | No guided tour: new users have to discover Radar, Matches and Add a job alone | 3 | Fixed (M6) |
| 16 | 1 Visibility of system status | App start | The boot screen is a spinner with no brand or message | 1 | Fixed (M6) |

Things that already held up and were left alone:

- **Error prevention (5):** deleting the account needs the word typed out; deleting a base CV asks
  first and names what will break; every send waits in the review queue.
- **Errors (9):** all error copy lives in `en.ts`, says what happened in plain words and offers a
  next step (for example "Retry it from the tracker").
- **Consistency (4):** one button set, one panel surface, one icon set, verb-first labels.
- **Visibility (1):** every source shows its health in Settings; streaming answers show as they
  arrive; long actions show a loading label ("Signing in…", "Looking for its job board…").

## Before and after

**1 · Undo instead of instant delete.** Before: pressing Discard on a draft bullet, the bin on a
conversation or the bin on a channel sent the delete at once. After: the item disappears, a toast
says what happened with an **Undo** button, and the request only goes out after 6 seconds. Undo
puts the item back in the same place. Closing the tab inside the window keeps the item, which is
the safe way round. (`lib/useUndoable.ts`, toast actions in `components/ui/Toast.tsx`.)

**2 · Demo notice on phones.** Before: phones showed nothing. After: a thin "Demo with sample
data" strip under the header on small screens; wider screens keep the full sentence.

**3 · Offline notice.** Before: silent failures. After: a strip under the header, "You are
offline. What you see may be out of date, and changes will not save until you are back.", which
goes away by itself when the connection returns (`lib/useOnline.ts`).

**4 · Page titles.** Before: "JobRadar" everywhere. After: "Matches · JobRadar",
"How JobRadar works · JobRadar" and so on, set by the shared `Page` frame.

**5 · Plain words.** Before → after: CV similarity → Closeness to your CV; Learned ranker → Like
jobs you kept before; AI rerank → AI read of the posting; Backlog → Later. The note under the
score now reads "Three things make up the score. A longer bar is a better fit; the weight is how
much each one counts."

**6 · Settings on phones.** Before: a long scroll. After: a sticky, sideways-scrolling row of
section chips under the header, the same list the desktop rail shows.

**7 · Shortcuts.** `g` then `r`, `m`, `a`, `c`, `k` or `s` jumps to Radar, Matches,
Applications, CV studio, Copilot or Settings; `n` opens Add a job; `?` opens Help. They pause
while you type in a field and are listed on the Help page.

**8 · Help page.** Before: none. After: `/help`, reached from a ? button in the header on every
page. It covers the daily loop in four steps, where each page is and what it is for, the three
parts of the score in plain words, shortcuts, and what happens to your data.

**9 · Show password.** Both password boxes have a Show/Hide button.

**10 · Try the demo.** In demo mode the sign-in page has a **Try the demo account** button that
signs in with one tap.

**11 · Copilot delete on touch.** The bin is always visible on small screens and appears on hover
or focus from tablet width up.

### 13. Matches filters (M5)

- **Before:** one "Track" dropdown. A student looking for internships and working-student jobs had
  to open every posting to find them, and could not narrow by country, level or date.
- **After:** a filter panel with quick picks ("Internships and working student", "Graduate
  programs", "Remote only", "Posted this week"), search, job type, level, country with "Also show
  remote jobs", work arrangement, field, date posted, company, "Open to students" and "Shows the
  pay". Each option shows how many matches it has, options with none are hidden, filters live in
  the URL, and an "All" tab lists every band. On phones the panel folds behind a "Filters (n)"
  button. Each row carries tags for its job type, level and pay. An empty filtered band offers
  "Search every band" and "Clear filters". Facets are worked out by matching-service
  (`PostingFacets`) and tested on 37 sample postings.

### 14. A front door for first-time visitors (M6)

- **Before:** opening the link from a CV showed a sign-in form and nothing about what JobRadar is.
- **After:** signed-out visitors land on `/start`. The hero says what the app does in one line, a
  live radar shows three sample matches, a strip names the sources and the student filters, "How it
  works" gives three steps, and "What you can do inside" has one card per part (Radar, Matches, Add
  a job, CV studio, Applications, Copilot). In the demo every card signs into the demo account and
  opens that part; with a real backend it goes through sign-in and comes back. Signed-in visitors
  get "Open my radar" instead of sign-up, and signing out returns here.

### 15. Guided tour (M6)

- **Before:** after onboarding, people had to find Radar, Matches and Add a job on their own.
- **After:** the first time the app opens in a browser, an eight-step tour dims the page and rings
  one control at a time (the rail on desktop, the bottom bar on phones) with a card that says what
  it is and what to do there. It shows "Step n of 8", has Back, Next and Skip, works with the arrow
  keys and Escape, keeps focus in the card and is remembered once finished. Help has "Take the tour
  again".

### 16. Loading screen (M6)

- **Before:** a small spinner on an empty page.
- **After:** a branded splash is painted by `index.html` before any script loads (the radar mark
  sweeping, "Sweeping for fresh jobs…"), and the React boot screen looks the same, so the hand-over
  does not jump. On the first visit in a session it stays up for under a second so the brand
  registers; after that it goes as soon as the app is ready. Every animation here, on the landing
  page and in the tour stops when the device asks for reduced motion.

## Regression checks for what broke overnight

Each problem that came up while the app was built now has a test or a CI guard, so it cannot come
back unnoticed:

| What broke | Guard |
|---|---|
| Pages build linked the manifest and icons from `/` instead of `/JobRadar/` | `src/test/manifest.test.ts` checks every manifest URL is relative and every icon file exists |
| Maven downloads failed on CI and cached `*.lastUpdated` files kept failing later runs | CI retries downloads, deletes `*.lastUpdated` before restoring the cache and uses a second mirror (`.github/maven/settings.xml`) |
| The gateway's per-user rate-limit test passed or failed depending on runner speed | `GatewayRateLimitIT` now costs 10 tokens a call with a 1-token-a-second refill and warms up first |
| Signal names leaked internal keys such as `llm` into the UI | `ScoreBreakdown.test.tsx` checks the plain name is shown and the key is not |
| A blocked host (LinkedIn) was fetched instead of going to the paste step | page test "add a job" checks LinkedIn opens the paste step and keeps the link |
| Pausing a source was open to every user | `SecurityTests.onlyAdminsMayPauseASource` and the "switches disabled for non-admins" page test |
| Deletes with no way back | page test "removes a channel only after the undo window, and Undo keeps it" |

## Still to do

All sixteen findings are fixed. Finding 13 landed in M5 and findings 14 to 16 in M6, each with page
tests (`src/test/pages.test.tsx`, `src/test/landing.test.tsx`).
