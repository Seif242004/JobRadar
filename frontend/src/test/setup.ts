import '@testing-library/jest-dom/vitest';
import { cleanup, configure } from '@testing-library/react';
import { afterAll, afterEach, beforeAll, beforeEach, vi } from 'vitest';
import { setRefreshFn, setSessionExpiredHandler } from '@/lib/http/client';
import { session } from '@/lib/http/session';
import { mockConfig } from '@/mocks/config';
import { resetDb } from '@/mocks/db';
import { server } from '@/mocks/server';
import { TOUR_KEY } from '@/features/tour/tourStore';

// A screen's code loads when it is first opened; with every test file running at once that can take over a second.
configure({ asyncUtilTimeout: 4000 });

mockConfig.latencyMs = 0;
mockConfig.tokenDelayMs = 0;
mockConfig.liveNotifications = false;

// jsdom gaps the app relies on.
Object.defineProperty(window, 'matchMedia', {
  writable: true,
  value: (query: string) => ({
    matches: false,
    media: query,
    onchange: null,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
    addListener: () => undefined,
    removeListener: () => undefined,
    dispatchEvent: () => false,
  }),
});

class StubObserver {
  observe() {
    /* no layout in jsdom */
  }
  unobserve() {
    /* no-op */
  }
  disconnect() {
    /* no-op */
  }
  takeRecords() {
    return [];
  }
}
vi.stubGlobal('ResizeObserver', StubObserver);
vi.stubGlobal('IntersectionObserver', StubObserver);

// No canvas in jsdom.
HTMLCanvasElement.prototype.getContext = () => null;
Element.prototype.scrollIntoView = () => undefined;
window.scrollTo = () => undefined;

// Node's fetch cannot resolve relative URLs; resolve "/api/..." against the jsdom origin.
const nativeFetch = globalThis.fetch;
globalThis.fetch = (input: RequestInfo | URL, init?: RequestInit) => {
  if (typeof input === 'string' && input.startsWith('/'))
    return nativeFetch(new URL(input, window.location.origin), init);
  return nativeFetch(input, init);
};

beforeAll(() => {
  server.listen({ onUnhandledRequest: 'error' });
});

// Page tests run as a returning visitor; the tour's own tests clear this.
beforeEach(() => {
  localStorage.setItem(TOUR_KEY, 'done');
});

afterEach(() => {
  cleanup();
  server.resetHandlers();
  resetDb();
  session.clear();
  setRefreshFn(null);
  setSessionExpiredHandler(null);
  localStorage.clear();
  sessionStorage.clear();
});

afterAll(() => {
  server.close();
});
