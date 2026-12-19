/** The seeded account the GitHub Pages demo signs in with (mock mode only). */
export const DEMO_ACCOUNT = { email: 'demo@example.com', password: 'radar-demo-2027' };
export const MOCK_MODE = import.meta.env.VITE_API_MOCK === 'true';
/**
 * Where the real site sends visitors who want to look around: a separate mock-mode build with sample
 * data that never calls the API, so trying it costs nothing. Empty when there is no demo site.
 */
export const DEMO_URL = MOCK_MODE ? '' : (import.meta.env.VITE_DEMO_URL ?? '');
