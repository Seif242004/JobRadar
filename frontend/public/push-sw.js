/* Web Push for JobRadar alerts. notification-service sends {"title","body","url","kind","id"}. */

// The worker's scope is <app>/push/, so the app itself lives one level up (/JobRadar/ on GitHub Pages).
const APP_BASE = new URL('../', self.registration.scope);

/** A link inside JobRadar: same-origin links as they are, anything else mapped onto the app's base. */
function appUrl(raw) {
  try {
    const target = new URL(raw || '', APP_BASE);
    if (target.origin === APP_BASE.origin && target.pathname.startsWith(APP_BASE.pathname))
      return target.href;
    // A server without FRONTEND_URL sends links like http://localhost:5173/postings/1; keep the path only.
    const path = target.pathname.replace(/^\/+/, '') + target.search + target.hash;
    return new URL(path, APP_BASE).href;
  } catch {
    return APP_BASE.href;
  }
}

self.addEventListener('push', (event) => {
  let data = {};
  try {
    data = event.data ? event.data.json() : {};
  } catch {
    data = { title: event.data ? event.data.text() : 'JobRadar' };
  }
  const url = appUrl(typeof data.url === 'string' ? data.url : '');
  event.waitUntil(
    self.registration.showNotification(data.title || 'JobRadar', {
      body: data.body || '',
      tag: data.id || undefined,
      icon: new URL('icons/icon-192.png', APP_BASE).href,
      data: { url },
    }),
  );
});

self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  // Only ever open JobRadar's own pages.
  const url = appUrl(event.notification.data?.url);
  event.waitUntil(
    (async () => {
      const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
      const open = windows.find((w) => w.url.startsWith(APP_BASE.href));
      if (!open) return self.clients.openWindow(url);
      // The app's pages are outside this worker's scope, so navigate() is refused; the page moves itself.
      open.postMessage({ type: 'jobradar:open', url });
      return open.focus();
    })(),
  );
});
