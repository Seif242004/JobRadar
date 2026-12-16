# 09. Frontend and wireframes

React 19 + TypeScript + Vite single-page app, server state in TanStack Query, routing with React
Router, the radar in raw WebGL2 ([ADR 0012](adr/0012-react-spa-with-tanstack-query.md)). It talks
only to the gateway (`/api/**`) and is served from the same origin, so no CORS preflight is needed in
production and a future `SameSite=Strict` refresh cookie will just work.

## Information architecture and routes

| Area | Route | Main data (query key) |
| --- | --- | --- |
| Landing (public) | `/start`: hero, how it works, one entry card per part. Signed-out visits to `/` land here | — |
| Auth | `/sign-in`, `/join?invite=` (invite code prefilled) | — |
| Onboarding wizard | `/welcome` (steps: tracks, CV, review drafts, channels, Gmail) | `profile`, `drafts` |
| Radar (home) | `/` | `matches({band:'HOT'})`, `matches/stats` |
| Matches | `/matches?band=&track=&q=&kind=&level=&country=&anywhere=&remote=&field=&company=&days=&students=&salary=` | `matches(filters)` (infinite, cursor) |
| Posting | `/postings/:postingId` | `posting(id)`, `match(id)`, `ats(id)` |
| CV studio | `/cv` (tabs: bullets, drafts, suggestions, base CVs, versions) | `profile`, `drafts`, `suggestions`, `cvVersion(id)` |
| Applications | `/applications` (tabs: review queue, kanban, stats) | `applications({status:'PROPOSED'})`, `applications`, `applications/stats` |
| Copilot | `/copilot`, `/copilot/:conversationId` | `conversations`, SSE stream |
| Notifications | `/notifications` | `notifications`, SSE stream |
| Settings | `/settings` (tabs: profile, tracks, channels, Gmail, usage, privacy, invites) | per tab; invites is ADMIN only |

Signed-in routes sit under one protected layout (`AppShell`) whose loader restores the session and
sends a user with an empty profile to `/welcome`. Each page is a lazy route, so the radar's WebGL code
loads only on the home screen. Tabs inside a page are search parameters (`/applications?tab=review`),
so they are linkable without multiplying routes.

Navigation: a left rail on desktop (Radar, Matches, Applications, CV, Copilot, Notifications,
Settings), a bottom tab bar on mobile (Radar, Matches, Applications, Copilot, More). Applications
carries a badge with the count of `PROPOSED` items in the review queue, the one number that asks the
user to act.

## State and data

- **Server state** lives only in TanStack Query. Mutations that the user expects to be instant
  (approve, skip, feedback, confirm draft) are optimistic with rollback on error.
- **Live updates.** One `EventSource` on `/api/notifications/stream` per tab; each event invalidates
  the matching query keys (`match.scored` → `matches`, `cv.tailored` → `applications`), so pages
  refresh without polling.
- **Auth.** The access token is kept in memory only. The refresh token is kept in `localStorage` so a
  reload can restore the session; on a `401` a single-flight refresh calls `/api/auth/refresh` and
  replays the request. The XSS exposure of that choice is bounded by the strict CSP, refresh rotation
  with reuse detection and a 30-day absolute lifetime ([12](12-observability-and-security.md#authentication-and-tokens));
  moving the refresh token to an `HttpOnly` cookie scoped to `/api/auth` is planned hardening.
- **Mock mode.** `npm run dev:mock` (`VITE_API_MOCK=true`) starts Mock Service Worker with handlers
  and fixtures that follow the OpenAPI shapes, so the whole UI runs, and its tests pass, with no backend.

## Design system tokens

Raw values are CSS custom properties in `frontend/src/styles/index.css`; one `data-theme` attribute on
`<html>` swaps the palette, and Tailwind v4's `@theme inline` exposes them as utilities (`bg-surface`,
`text-ink-2`, `border-line`).

| Token | Dark (default) | Light | Use |
| --- | --- | --- | --- |
| `--canvas` / `--surface` / `--raised` | `#0f1b2d` / `#15243a` / `#1b2d47` | `#eef3f1` / `#ffffff` / `#f5f8f7` | page, cards, overlays |
| `--line` / `--line-strong` | `#26395a` / `#3a5680` | `#d3ddda` / `#a9bab5` | borders (elevation by border first, shadow only for overlays) |
| `--ink` / `--ink-2` / `--ink-3` | `#e6eef5` / `#a9bacd` / `#8499b1` | `#13233a` / `#3c4e66` / `#56677d` | primary, secondary, tertiary text |
| `--accent` | `#2fc1b4` | `#0b7d74` | primary action, radar sweep, focus |
| `--hot` / `--warm` / `--backlog` / `--deadline` | `#ff6884` / `#f2b04c` / `#93a9cf` / `#b892f4` | `#c6244a` / `#8f5a00` / `#45608f` / `#6e3fc2` | band chips and radar blips, the only other saturated hues |
| `--danger` / `--success` | `#ff7a7a` / `#5fd39a` | `#b3261e` / `#1c7c4c` | destructive actions and `NEW_*` flags / confirmations |

Type: Bricolage Grotesque for display headings, Figtree for UI text, both variable fonts bundled
with the app (no third-party font requests); scale from `--text-xs` (12 px) to `--text-4xl` (48 px).
Spacing on Tailwind's 4 px grid. Radius 4 / 6 / 10 / 14 px. Motion: `--duration-fast` 120 ms,
`--duration-base` 200 ms, `--ease-out` `cubic-bezier(0.2, 0.7, 0.2, 1)`. Bands are never shown by
colour alone: each chip carries its label (HOT, WARM).

## The radar visualisation

The home screen is a radar: each blip is a posting matched to the user in the last seven days.

- **Mapping.** Radius = posting age on a log scale (`log1p(age / 90 min)`, centre = just published,
  rim = the user's maximum posting age, 21 days by default), so the first hours take most of the disc
  and freshness literally reads as "closer". Bearing = the posting's track sector (each track owns a
  slice of the disc) plus a stable hash of the posting ID, so a blip keeps its place across reloads.
  Blip size and brightness follow fit on a power curve (a 90 stands out from a 70); colour = band.
- **One geometry module.** `features/radar/geometry.ts` holds these pure functions; the WebGL renderer,
  the SVG fallback and the DOM interaction layer all use it, so they agree on where a blip is, and it
  is unit-tested without a GPU.
- **Rendering.** WebGL2, two draw calls per frame. (1) One full-screen triangle whose fragment shader
  draws the scope: for each pixel it computes polar coordinates, draws the age rings passed as a
  uniform array, and the sweep trail from the angular distance to `u_sweep` (advanced each frame by
  `requestAnimationFrame`), fading exponentially behind the beam. (2) `gl.POINTS` from one interleaved
  vertex buffer (position, size, colour, intensity, bearing, highlight); the vertex shader sets
  `gl_PointSize` from fit and device pixel ratio, the fragment shader draws a soft disc that flares
  when the sweep has just passed its bearing.
- **Interaction** is a DOM layer of invisible, focusable buttons positioned with the same geometry,
  so hover, click and keyboard focus need no GPU picking or readback, and each blip has an accessible
  name ("Backend Intern at Instabug, fit 91, 23 minutes ago").
- **Cost.** A few hundred points at most; the buffer is rewritten only when the match query changes.
  The loop stops when the tab is hidden or the canvas is off-screen (`IntersectionObserver`).
- **Fallbacks.** No WebGL2: an SVG radar from the same geometry. `prefers-reduced-motion`: the sweep
  stops (a `u_motion` uniform) and blips do not pulse. The same matches are always listed beside the
  radar as "Top matches".

## Wireframes

```
SIGN IN                                  ONBOARDING 1/5 · Tracks and preferences
┌──────────────────────────────┐         ┌──────────────────────────────────────────────┐
│  ◎ JobRadar                  │         │ ●──○──○──○──○   Tracks                       │
│  Email    [______________]   │         │ [Backend ✕] [AI engineer ✕] [+ Add track]    │
│  Password [______________]   │         │ Level  (•) Intern (•) Junior ( ) Mid         │
│  [ Sign in ]                 │         │ Where  [Cairo ✕] [Remote from Egypt ✕]       │
│  Invite only. Got a code?    │         │ Types  [x] Full time [x] Internship          │
│  → Use invite link           │         │ Max posting age [ 21 ] days                  │
└──────────────────────────────┘         │                  [Back]  [Continue]          │
                                         └──────────────────────────────────────────────┘
ONBOARDING 2/5 · Your CV                 ONBOARDING 3/5 · Review drafts
┌──────────────────────────────────┐     ┌──────────────────────────────────────────────┐
│ ┌────────────┐ ┌────────────────┐│     │ 14 drafts from CV.pdf      [Confirm 11 clean]│
│ │ Upload PDF │ │ Build it by    ││     │ EXPERIENCE · Acme — Backend intern            │
│ │            │ │ chat (~10 min) ││     │ "Built a booking API in Spring Boot …"       │
│ └────────────┘ └────────────────┘│     │   from: "Developed train booking backend…"   │
│ or import v1 JSON                │     │   [Edit] [Reject] [Confirm]                  │
│ English CVs only. The PDF is     │     │ ! NEW_NUMBER "40%" not in your CV text       │
│ read once and not stored.        │     │   [Edit] [Reject] [Confirm anyway]           │
└──────────────────────────────────┘     └──────────────────────────────────────────────┘
ONBOARDING 4/5 Channels · 5/5 Gmail      RADAR HOME
┌──────────────────────────────────┐     ┌──────────────────────────────────────────────┐
│ Apply-now alerts  [ntfy topic___]│     │ Radar  ·  3 hot  12 warm      [Review (4)]   │
│ [ ] Telegram  [x] Web Push       │     │      .  Backend  .        │ Top matches       │
│ Quiet hours [23:00]–[08:00]      │     │   .   ◉ ·    ·     .      │ 91 HOT Instabug   │
│ ──────────────────────────────── │     │  .  ·  ( ◎ )  ·  ◉  .     │   Backend intern  │
│ Send approved applications from  │     │   .  ·   ·  ◉    .        │   23 min · Cairo  │
│ your Gmail. Scope: send + one    │     │      .  AI eng.  .        │ 84 WARM Swvl …    │
│ label. [Connect Gmail] [Skip]    │     │ ring = age · size = fit   │ [See all matches] │
└──────────────────────────────────┘     └──────────────────────────────────────────────┘
MATCHES                                  POSTING DETAIL
┌──────────────────────────────────┐     ┌──────────────────────────────────────────────┐
│ [HOT][WARM][BACKLOG][DEADLINE]   │     │ ← Backend Intern · Instabug · Cairo (hybrid)  │
│ Track [All ▾]  Sort [Priority ▾] │     │ 91 HOT · 23 min · Greenhouse · trust 0.95    │
│ ┌──────────────────────────────┐ │     │ Why 91: embedding 0.71 · ranker 0.88 · LLM 92 │
│ │91 HOT Backend Intern·Instabug│ │     │ "Spring Boot + Kafka match your Acme bullets"│
│ │23 min · Cairo · Backend track│ │     │ ATS: Backend CV 82 · AI CV 61 (missing: k8s) │
│ │[Open] [Save] [Skip]          │ │     │ CV for this posting: v12 (1 page) [Preview]  │
│ └──────────────────────────────┘ │     │ [Add to review queue] [Skip] [Ask copilot]   │
│ … infinite scroll (cursor)       │     │ Description ▾                                │
└──────────────────────────────────┘     └──────────────────────────────────────────────┘
CV STUDIO · Suggestions                  REVIEW QUEUE
┌──────────────────────────────────┐     ┌──────────────────────────────────────────────┐
│ Bullets | Drafts(3) | Suggestions│     │ 4 waiting · 6 of 10 sends left today         │
│ exp-e-and-api-1                  │     │ [x] 91 Instabug · Backend Intern · email     │
│ - Built REST endpoints for train │     │     CV v12 · note ▸   [Skip] [Later] [✓]     │
│ + Built Spring Boot REST APIs for│     │ [x] 84 Swvl · Junior Backend · email         │
│ + train booking (3 services)     │     │ [ ] 77 Valu · AI Intern · web form (you send)│
│   Rationale: names the stack     │     │     [Open apply page]  [Mark applied]        │
│ ! NEW_SKILL "Kafka" not in CV    │     │ [ Approve 2 selected ]                       │
│ [Reject] [Edit] [Accept]         │     │ Nothing is sent until you approve it.        │
└──────────────────────────────────┘     └──────────────────────────────────────────────┘
APPLICATIONS (kanban)                    COPILOT
┌──────────────────────────────────┐     ┌──────────────────────────────────────────────┐
│Approved│ Sent  │Interview│Closed │     │ Conversations ▸ │ You: fits for backend today?│
│Swvl    │Instab.│ Valu    │Fawry  │     │                 │ > search_postings(backend) │
│        │d+3    │ Thu 11am│ghosted│     │                 │ ┌ 91 Instabug ┐┌ 84 Swvl ┐  │
│ drag a card to change status;    │     │                 │ Copilot: Two strong ones…  │
│ Stats: 18 sent · 4 interviews    │     │                 │ [Ask anything____] [Send]  │
│ (22% within 20 days)             │     │ Copilot proposes; you approve in Review.     │
└──────────────────────────────────┘     └──────────────────────────────────────────────┘
NOTIFICATIONS                            SETTINGS
┌──────────────────────────────────┐     ┌──────────────────────────────────────────────┐
│ ● Apply now: Instabug (91) 23 min│     │ Profile | Tracks | Channels | Gmail | Usage  │
│   CV ready → [Review]            │     │ Privacy                                       │
│ ○ 12 warm matches (3 h batch)    │     │ Gmail: connected as you@gmail.com [Disconnect]│
│ ○ Follow up with Swvl (day 8)    │     │ AI usage today: 41 calls · $0.00 (free tier)  │
│ [Mark all read]                  │     │ Danger zone: [Export my data] [Delete account]│
└──────────────────────────────────┘     └──────────────────────────────────────────────┘
```

## Mobile layout

- Breakpoints 375, 768, 1280. Below 768 px: bottom tabs, single column, the radar shrinks to a
  320 px square above the list, and the side panels become full-screen sheets.
- The review queue becomes one card per screen with swipe right to approve, left to skip, plus
  visible buttons (swipe is never the only way). Bulk approve stays as a sticky bottom bar.
- Kanban turns into a status picker plus list; no horizontal board on a phone.
- CV PDFs open via a signed, short-lived URL so they render in the phone's viewer.

## Accessibility

- WCAG 2.2 AA: contrast ≥ 4.5:1 for text, focus ring 2 px `--accent` on every interactive element,
  targets ≥ 44 × 44 px on touch.
- Full keyboard use: `j`/`k` move in lists, `a` approve, `s` skip in the review queue, `/` focuses
  copilot input; dialogs trap and restore focus.
- Streaming chat output is in an `aria-live="polite"` region updated per sentence, not per token.
- Posting text uses `dir="auto"` so Arabic snippets render right-to-left inside English cards.
- Animations honour `prefers-reduced-motion`; nothing essential is shown only by motion or colour.

## First impression

- **Splash:** `index.html` paints the radar mark and "Sweeping for fresh jobs…" before any script
  runs (inline CSS only, so the `script-src 'self'` CSP still holds). `main.tsx` fades it out after
  the first render; the React `BootScreen` looks the same.
- **Landing:** `features/landing/LandingPage.tsx` at `/start`.
- **Guided tour:** `features/tour/`. Controls carry `data-tour="..."`; the tour rings the first
  visible one, so the same steps work on the desktop rail and the phone bottom bar. Done is kept in
  `localStorage` (`jobradar.tour.v1`); Help restarts it.
