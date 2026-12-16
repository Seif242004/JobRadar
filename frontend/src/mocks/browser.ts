import { setupWorker } from 'msw/browser';
import { handlers } from './handlers';

/** Starts the mock backend in the browser (VITE_API_MOCK=true). Non-API requests pass through. */
export async function startMockWorker() {
  const worker = setupWorker(...handlers);
  await worker.start({
    onUnhandledRequest: 'bypass',
    serviceWorker: { url: `${import.meta.env.BASE_URL}mockServiceWorker.js` },
    quiet: true,
  });
  console.info(
    '[jobradar] Mock mode: sign in with any email and a password of 10+ characters. Invite code: RADAR-2027.',
  );
}
