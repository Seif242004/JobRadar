# ADR 0012: React single-page app with TanStack Query

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

v1 had a one-page, read-only local dashboard. v2 needs an authenticated, multi-screen app (radar,
matches, CV studio, review queue, tracker, copilot chat with streaming), live updates, a mobile layout
and a demo that runs without a backend.

## Decision

React 19 + TypeScript + Vite, React Router for routes, **TanStack Query** for all server state
(caching, invalidation, optimistic updates, infinite cursor lists), no global client-state library
beyond small React contexts, Tailwind CSS v4 over CSS custom-property design tokens (light and dark
themes), SSE via `EventSource` for live updates and chat, an SVG radar, and **MSW** for a full mock mode and for tests
([09](../09-frontend-and-wireframes.md)). Served as static files from the same origin as `/api`.

## Consequences

- Server state handled by a library built for it; little hand-written loading and cache code.
- Static hosting: the web image is a small Caddy or nginx container; no Node server in production.
- No server-side rendering: first paint depends on JavaScript; acceptable for a signed-in app.
- The radar started as hand-written WebGL2 with an SVG fallback. The Dec 2026 redesign moved it to
  SVG only: it now follows the light and dark themes, prints zone names and company initials, and a
  hundred dots are cheap in SVG, so one renderer is simpler to keep right.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Next.js | SSR and a Node runtime are unnecessary for an authenticated app behind a Java gateway; adds a server to host. |
| Redux Toolkit / RTK Query | Capable; TanStack Query alone covers the needs with less boilerplate. |
| Angular | Heavier; the owner's and v1's experience is React. |
| Three.js or WebGL for the radar | A 2D scope of at most a few hundred dots with text on it is simpler in SVG. |
| Server-rendered Thymeleaf + htmx | Simple, but streaming chat, the radar and offline mock mode fit an SPA better. |
