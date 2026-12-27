/*
 * Keeps the site's own files on the device, so opening JobRadar again does not wait for them.
 *
 * - Built files under assets/ carry a hash in their name and never change: served from the device.
 * - The page itself always comes from the network, so a new version shows at once. Only when the network
 *   is gone or takes over 2.5 seconds does the last copy open instead.
 * - Nothing else is touched: not the API (it holds personal data), not the demo, not push alerts.
 *
 * To switch it off, publish this file with only: self.registration.unregister().
 */
const CACHE = 'jobradar-site-1';
/** About three versions of the site; the oldest files go first. */
const MAX_FILES = 200;
const PAGE_WAIT_MS = 2500;
const APP = new URL(self.registration.scope);

/** What the service worker is to do with a request: 'page', 'file', 'boot' or null (leave it alone). */
function kindOf(request) {
  if (request.method !== 'GET') return null;
  const url = new URL(request.url);
  if (url.origin !== APP.origin || !url.pathname.startsWith(APP.pathname)) return null;
  const path = url.pathname.slice(APP.pathname.length);
  if (/^(demo|api|push)(\/|$)/.test(path)) return null;
  if (request.mode === 'navigate') return 'page';
  if (path.startsWith('assets/')) return 'file';
  return path === 'theme-boot.js' ? 'boot' : null;
}

/** Keeps the front page and fetches the files it names, so the first page after a new version is quick too. */
async function keepPage(response) {
  const cache = await caches.open(CACHE);
  const html = await response.clone().text();
  await cache.put(APP.href, response);
  const files = [...html.matchAll(/(?:src|href)="([^"]*\/?assets\/[^"]+)"/g)].map(
    (m) => new URL(m[1], APP).href,
  );
  await Promise.all(files.map((url) => file(new Request(url)).catch(() => undefined)));
  const kept = await cache.keys();
  await Promise.all(kept.slice(0, Math.max(0, kept.length - MAX_FILES)).map((old) => cache.delete(old)));
}

async function file(request) {
  const cache = await caches.open(CACHE);
  const kept = await cache.match(request.url);
  if (kept) return kept;
  const fresh = await fetch(request);
  if (fresh.ok) await cache.put(request.url, fresh.clone());
  return fresh;
}

async function boot(event) {
  const cache = await caches.open(CACHE);
  const kept = await cache.match(event.request.url);
  const refresh = fetch(event.request).then(async (fresh) => {
    if (fresh.ok) await cache.put(event.request.url, fresh.clone());
    return fresh;
  });
  if (!kept) return refresh;
  event.waitUntil(refresh.catch(() => undefined));
  return kept;
}

async function page(event) {
  const fresh = fetch(event.request);
  // GitHub Pages answers a deep link with the app and a 404 status: show it, keep only the front page.
  event.waitUntil(
    fresh
      .then((r) =>
        r.ok && new URL(event.request.url).pathname === APP.pathname ? keepPage(r.clone()) : null,
      )
      .catch(() => undefined),
  );
  const cache = await caches.open(CACHE);
  const kept = await cache.match(APP.href);
  if (!kept) return fresh;
  const slow = new Promise((done) => setTimeout(() => done(kept), PAGE_WAIT_MS));
  return Promise.race([fresh.catch(() => kept), slow]);
}

self.addEventListener('install', (event) => {
  self.skipWaiting();
  event.waitUntil(fetch(APP.href).then((r) => (r.ok ? keepPage(r) : undefined)));
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    (async () => {
      const names = await caches.keys();
      await Promise.all(
        names.filter((n) => n.startsWith('jobradar-site-') && n !== CACHE).map((n) => caches.delete(n)),
      );
      await self.clients.claim();
    })(),
  );
});

self.addEventListener('fetch', (event) => {
  const kind = kindOf(event.request);
  if (kind === 'page') event.respondWith(page(event));
  else if (kind === 'file') event.respondWith(file(event.request));
  else if (kind === 'boot') event.respondWith(boot(event));
});
