import { setupWorker } from 'msw/browser';
import { DEMO_USER_ID, db } from './db';
import { handlers } from './handlers';

/**
 * A CV lives in the visitor's own browser, so the demo's student came without one and CV studio opened on
 * "Not added yet". The first visit makes it from the sample profile; one the visitor added stays.
 */
async function giveDemoCv() {
  const [{ loadResume, saveResume }, { resumeFromProfile }] = await Promise.all([
    import('@/features/resume/storage'),
    import('@/features/resume/fromProfile'),
  ]);
  const profile = db.profiles.get(DEMO_USER_ID);
  if (profile && !loadResume())
    saveResume({
      ...resumeFromProfile(profile),
      summary:
        'Final-year computer engineering student in Cairo with two backend internships. I build Java and Spring Boot services and applied AI projects, and I look for a role where both meet.',
    });
}

/** Starts the mock backend in the browser (VITE_API_MOCK=true). Non-API requests pass through. */
export async function startMockWorker() {
  const worker = setupWorker(...handlers);
  await worker.start({
    onUnhandledRequest: 'bypass',
    serviceWorker: { url: `${import.meta.env.BASE_URL}mockServiceWorker.js` },
    quiet: true,
  });
  await giveDemoCv();
  console.info(
    '[jobradar] Mock mode: sign in with any email and a password of 10+ characters. Invite code: RADAR-2027.',
  );
}
