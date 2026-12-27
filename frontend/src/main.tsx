import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import '@/styles/index.css';
import { App } from '@/app/App';
import { reloadOnNewRelease } from '@/app/newRelease';
import { watchInstall } from '@/lib/install';
import { applyTheme, watchSystemTheme } from '@/lib/theme';
import { scopeStorage } from '@/lib/storageScope';
import { followPushClicks } from '@/lib/webPush';

// The demo site shares this origin with the real one; its storage gets its own keys (lib/storageScope).
if (import.meta.env.VITE_DEMO_SITE === 'true') scopeStorage('jobradar.demo:');

applyTheme();
watchSystemTheme();
followPushClicks();
reloadOnNewRelease();
watchInstall();

async function start() {
  // GitHub Pages answers a deep link into the demo (/JobRadar/demo/matches) with the real site's 404
  // page, which is this app. Send it to the demo's own front door instead of a "not found".
  const demoUrl = import.meta.env.VITE_DEMO_URL;
  if (demoUrl && import.meta.env.VITE_API_MOCK !== 'true' && window.location.pathname.startsWith(demoUrl)) {
    window.location.replace(demoUrl);
    return false;
  }
  // Mock mode: MSW answers every /api call in the browser, so the app runs with no backend.
  if (import.meta.env.VITE_API_MOCK === 'true') {
    const { startMockWorker } = await import('@/mocks/browser');
    await startMockWorker();
  }
  const root = document.getElementById('root');
  if (!root) throw new Error('#root missing');
  createRoot(root).render(
    <StrictMode>
      <App />
    </StrictMode>,
  );
  return true;
}

/**
 * Fades the splash out once the app has painted. On the very first visit it stays up for a moment so the
 * brand registers instead of flashing; after that it goes as soon as it can. It used to wait on every
 * opening of the installed app, which starts a new browser session each time.
 */
function hideSplash() {
  const splash = document.getElementById('splash');
  if (!splash) return;
  const firstVisit = localStorage.getItem('jobradar.splash') !== 'seen';
  localStorage.setItem('jobradar.splash', 'seen');
  const wait = firstVisit ? Math.max(0, 900 - performance.now()) : 0;
  window.setTimeout(() => {
    splash.classList.add('gone');
    window.setTimeout(() => {
      splash.remove();
    }, 300);
  }, wait);
}

void start().then((started) => {
  if (!started) return;
  requestAnimationFrame(hideSplash);
  // Keeps the site's files on the device for the next visit (public/site-sw.js). After the page has
  // loaded, so it never competes with it. The demo has its own worker, the mock API.
  if (import.meta.env.PROD && import.meta.env.VITE_API_MOCK !== 'true' && 'serviceWorker' in navigator) {
    const register = () => {
      navigator.serviceWorker.register(`${import.meta.env.BASE_URL}site-sw.js`).catch(() => undefined);
    };
    if (document.readyState === 'complete') register();
    else window.addEventListener('load', register, { once: true });
  }
});
