# JobRadar web app

The JobRadar v2 single-page app: a radar of fresh, well-fitting postings, the matches list, posting
detail with score explanations, the CV studio, the application review queue and tracker, the
copilot chat, notifications and settings. Every request goes through the gateway under `/api/...`.

The app is built around one image: a **radar**. The disc is split into Today, This week and
Earlier; newer jobs sit closer to the middle, colour is the fit (top, good, possible) and bigger
dots fit better. The scope is one SVG in the theme's colours under a DOM layer of buttons, so the
radar works with touch, a keyboard and a screen reader. Tapping a dot shows the job under it.

## Quick start

```bash
npm ci
npm run dev:mock          # the whole app on mock data, no backend needed
npm run dev               # proxies /api to VITE_GATEWAY_URL (default http://localhost:8080)
```

Mock mode signs in with **any email and a password of 10+ characters** (`demo@example.com` is
the seeded, onboarded student). To try the onboarding wizard, create an account with the invite
code **`RADAR-2027`**.

| Script                             | What it does                                                             |
| ---------------------------------- | ------------------------------------------------------------------------ |
| `npm run dev` / `npm run dev:mock` | Vite dev server on port 5173, against the gateway or MSW                 |
| `npm run build`                    | type-check (`tsc -b`) and production build into `dist/`                  |
| `npm run typecheck`                | `tsc -b --noEmit`                                                        |
| `npm run lint`                     | ESLint (typescript-eslint strict + stylistic, type-aware), zero warnings |
| `npm test -- --run`                | Vitest + Testing Library, once                                           |
| `npm run test:server`              | Every API call against a real local server (never the live one)          |
| `npm run format` / `format:check`  | Prettier                                                                 |

Environment (see `.env.example`): `VITE_API_MOCK` (`true` for mock mode) and `VITE_GATEWAY_URL`
(dev proxy target). No secrets are read by the frontend.

> **npm note.** npm 10's peer resolver crashes on this dependency tree
> (`Cannot read properties of null (reading 'edgesOut')`). The lockfile was resolved with legacy
> peer handling, and `.npmrc` sets `legacy-peer-deps=true` so `npm ci` and `npm install` work.
> `npm audit` reports 0 vulnerabilities.

## Stack

React 19, TypeScript (strict, `noUncheckedIndexedAccess`), Vite 7, React Router 7 data routers
(lazy route modules, loaders for the session and onboarding redirects), TanStack Query 5, zod 4
for every response, Tailwind CSS 4 with a token design system, MSW 2, Vitest 4, dnd-kit for the
kanban, react-markdown for copilot answers. Fonts: Bricolage Grotesque (display) and Figtree
(text), self-hosted through Fontsource.

## Design system

Tokens live in `src/styles/index.css` as CSS variables for a dark theme (default, chart-navy) and
a cool light theme, mapped into Tailwind with `@theme inline` (`bg-canvas`, `bg-surface`,
`text-ink-2`, `border-line`, `text-accent-strong`, `bg-hot`...). The theme follows the system
setting unless chosen in Settings. Focus is always visible, every control is reachable by
keyboard, text meets WCAG AA contrast in both themes, and `prefers-reduced-motion` stops the
sweep and all non-essential transitions. Layouts work from 375 px (bottom navigation on phones,
a rail from `md`).

## Structure

```
src/
  api/            one typed module per service (zod schemas + calls) and the query-key factory
  app/            router, shell (rail, top bar, bell), error boundaries, query client
  components/ui   buttons, fields, tabs, dialog, toasts, skeletons, empty/error states, bar chart
  components/domain  fit score, band mark, trust badge, PDF link, ATS comparison, logo
  features/       auth, onboarding, radar, matches, posting, cv-studio, applications,
                  copilot, notifications, settings
  i18n/           all user-facing strings (en.ts) and a tiny formatter
  lib/            http client and session, SSE parser, word diff, time, theme
  mocks/          MSW handlers, in-memory db and seeded sample data (Cairo, Alexandria, remote)
  test/           test setup and render helpers, page-level tests
```

### Auth and the HTTP client

`src/lib/http/client.ts` is the only way the app talks to the gateway. The access token lives in
memory; the refresh token in `localStorage` (`jobradar.refreshToken`) so a reload can mint a new
access token in the route loader. On a 401 the client refreshes once (concurrent 401s share one
refresh, because the identity service rotates refresh tokens and revokes the family on reuse) and
retries once; a second failure clears the session and sends the user to sign-in. Errors are RFC
9457 problem details turned into `ApiError` (with `.code`, the last segment of the problem type,
e.g. `daily-cap-reached`). Approve and tailor calls send an `Idempotency-Key`.

### Streaming

The copilot (`POST /api/agent/{id}/messages`) and live notifications
(`GET /api/notifications/stream`) are read with `fetch` and a WHATWG-compliant SSE parser
(`src/lib/sse.ts`), because `EventSource` cannot send an `Authorization` header or a POST body.
Copilot events: `token`, `tool_call`, `tool_result`, `done`, `error`. The stop button aborts the
request. Notifications reconnect with capped exponential backoff.

## API contract assumptions

The services are still being built, so the frontend codifies the contracts it expects in
`src/api/*.ts` (zod schemas are the source of truth; a mismatch fails loudly as `ContractError`).
Beyond docs 06 and 16, it assumes:

| Area               | Endpoints                                                                                                                                                                                                                                                           |
| ------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Auth               | `POST /auth/login`, `/auth/register` (`inviteCode`), `/auth/refresh`, `/auth/logout` → `{accessToken, refreshToken, expiresIn?}`; `GET/PATCH/DELETE /users/me`; `POST /users/me/password` → new token pair                                                          |
| Profile            | `GET /profile/me` (with `onboardedAt`), `PUT /profile/me/preferences`, `PUT /profile/me/header`, `POST /profile/me/onboarding/complete`                                                                                                                             |
| Bullets            | `POST /profile/me/bullets`, `PATCH /profile/me/bullets/{id}` (`text`, `archived`), `PUT /profile/me/bullets/order` (`{section, ids}`)                                                                                                                               |
| Drafts and imports | `GET /profile/me/drafts`, `POST .../drafts/{id}/confirm`, `DELETE .../drafts/{id}`, `POST .../import/cv-pdf` (multipart → `{drafts, header?}`), `POST .../import` (v1 JSON)                                                                                         |
| Suggestions        | `GET /profile/me/suggestions` (`flags: [{kind: NEW_SKILL or NEW_NUMBER, value}]`), `POST .../{id}/accept` (`{acknowledgedFlags}`), `POST .../{id}/reject`                                                                                                           |
| Base CVs, tracks   | `POST/PUT/DELETE /profile/me/base-cvs`, `/profile/me/tracks`                                                                                                                                                                                                        |
| Matching           | `GET /matches?band&trackId&remote&minFit&limit&cursor`, `GET /matches/{postingId}` (with `explanation.signals`, `bestBullets`, keywords), `GET /matches/stats`, `POST /matches/{id}/feedback`                                                                       |
| Postings           | `GET /postings/{id}`                                                                                                                                                                                                                                                |
| Tailoring          | `POST /cv`, `GET /cv?postingId`, `GET /cv/{id}`, `GET /cv/{id}/pdf`, `GET /ats/{postingId}`                                                                                                                                                                         |
| Applications       | `GET /applications?status&cursor`, `POST /applications`, `POST /applications/{id}/approve`, `POST /applications/{id}/status`, `GET /applications/stats` (cap, weekly, response rate, interviews within 21 days)                                                     |
| Notifications      | `GET /notifications?cursor` (`unreadCount`), `POST /notifications/{id}/read`, `POST /notifications/read-all`, `GET /notifications/stream` (event `notification`), `GET/PUT /notifications/preferences`, `GET/POST/PUT/DELETE /channels`, `POST /channels/{id}/test` |
| Copilot            | `GET/POST /agent` (`mode: DEFAULT or CV_BUILDER`), `GET/DELETE /agent/{id}`, `POST /agent/{id}/messages` (SSE). CV-builder mode expects a `draft_bullets` tool.                                                                                                     |
| LLM usage          | `GET /llm/usage?days` → `{days, byPurpose, budget}`                                                                                                                                                                                                                 |

Lists use cursor pages: `{items, nextCursor}`.

## Mock mode

`src/mocks` holds an in-memory backend seeded deterministically: an invented student in Cairo,
48 postings from invented companies (Nilewave Payments, Delta Cloudworks, Sahel AI Labs, Pharos
Health Systems...) across Cairo, Giza, Alexandria and remote, from minutes to three weeks old,
three tracks, suggestions with flagged numbers and skills, a review queue, a kanban history,
notifications and 30 days of LLM usage. The copilot is scripted: it streams tokens, calls
`search_postings` (or `propose_application` when asked to apply, or `draft_bullets` in CV-builder
mode), streams the tool result and finishes with a markdown answer. A live notification arrives
every 45 seconds. Nothing in `src/mocks` is part of a production build.

## Tests

`npm test -- --run` covers the client's refresh logic, the SSE parser, the radar geometry
(age → radius, fit → intensity and size, sectors), the word diff and flag marking, accepting a
flagged suggestion, the review queue (select-all, cap guard, bulk approve stopping at
`daily-cap-reached`), the chat model, and page-level flows on MSW: sign-in and session restore,
onboarding redirect, the radar's SVG fallback, matches tabs, posting detail and tailoring,
notifications, and a streamed copilot reply with tool cards. Tests never touch the network.

## Docker

```bash
docker build -t jobradar-web .
docker run -p 8080:8080 -e GATEWAY_URL=http://gateway:8080 jobradar-web
```

A multi-stage build (Node 22 → unprivileged nginx on port 8080). `deploy/default.conf.template`
is rendered at start with `GATEWAY_URL`: `/api/` is proxied to the gateway with buffering off and
a one-hour read timeout so SSE streams stay open, hashed assets are cached for a year,
`index.html` is not cached, client routes fall back to `index.html`, and `/healthz` answers for
health checks. `deploy/security-headers.conf` sets a strict CSP and related headers.
