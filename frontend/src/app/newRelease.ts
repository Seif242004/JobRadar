const KEY = 'jobradar.reloadedAt';
/** Two reloads closer together than this mean the file is really missing, not just renamed. */
const AGAIN_MS = 60_000;

/**
 * A tab left open over a new release still knows the old release's file names, which are gone from the
 * server, so opening a page it has not shown yet would fail. Loading the page again brings the new
 * release; once, and only while online, so a real outage shows its error instead of a reload loop.
 */
export function reloadOnNewRelease(reload: () => void = () => window.location.reload()) {
  const onError = (event: Event) => {
    let last = 0;
    try {
      last = Number(sessionStorage.getItem(KEY)) || 0;
      sessionStorage.setItem(KEY, String(Date.now()));
    } catch {
      return;
    }
    if (!navigator.onLine || Date.now() - last < AGAIN_MS) return;
    event.preventDefault();
    reload();
  };
  window.addEventListener('vite:preloadError', onError);
  return () => {
    window.removeEventListener('vite:preloadError', onError);
  };
}
