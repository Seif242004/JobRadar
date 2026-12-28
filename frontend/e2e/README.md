# The site at iPhone size

`walk.phone.ts` signs in as invented people and goes through every screen in Safari's engine, with room for
the clock and the home bar. It fails when a window opens under the clock, leaves a gap at the sides, or
something is wider than the screen. GitHub runs it on every change to the site (`.github/workflows/phone.yml`)
and keeps the pictures with the run for a week, under Artifacts.

To run it here, start the server with the invite code `test-only` and `FRONTEND_ORIGIN=http://localhost:4173`,
then:

```sh
VITE_API_BASE_URL=http://localhost:8080/api npm run build
node e2e/phone-edges.mjs dist
npx vite preview --port 4173 &
npm run test:phone
```

Everyone in `people.ts` is invented. Never put a real person's CV there.
