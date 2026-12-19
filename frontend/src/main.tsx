import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import '@/styles/index.css';
import { App } from '@/app/App';
import { applyTheme, watchSystemTheme } from '@/lib/theme';
import { followPushClicks } from '@/lib/webPush';

applyTheme();
watchSystemTheme();
followPushClicks();

async function start() {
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
}

/**
 * Fades the splash out once the app has painted. On a first visit in this browser session it stays
 * up for a moment so the brand registers instead of flashing; after that it goes as soon as it can.
 */
function hideSplash() {
  const splash = document.getElementById('splash');
  if (!splash) return;
  const firstVisit = sessionStorage.getItem('jobradar.splash') !== 'seen';
  sessionStorage.setItem('jobradar.splash', 'seen');
  const wait = firstVisit ? Math.max(0, 900 - performance.now()) : 0;
  window.setTimeout(() => {
    splash.classList.add('gone');
    window.setTimeout(() => {
      splash.remove();
    }, 300);
  }, wait);
}

void start().then(() => {
  requestAnimationFrame(hideSplash);
});
