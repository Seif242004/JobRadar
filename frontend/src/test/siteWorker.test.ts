import { readFileSync } from 'node:fs';
import { beforeEach, expect, it, vi } from 'vitest';

/** Runs public/site-sw.js against a small stand-in for the browser's cache and network. */
const APP = 'https://site.example/JobRadar/';
const code = readFileSync('public/site-sw.js', 'utf8');

type Handler = (event: unknown) => void;
let handlers: Record<string, Handler>;
let network: ReturnType<typeof vi.fn>;
let kept: Map<string, Response>;

beforeEach(() => {
  handlers = {};
  kept = new Map();
  network = vi.fn((request: string | { url: string }) => {
    const url = typeof request === 'string' ? request : request.url;
    return Promise.resolve(
      new Response(url === APP ? `<script src="/JobRadar/assets/index-A1.js"></script>` : `body of ${url}`),
    );
  });
  const cache = {
    match: (url: string) => Promise.resolve(kept.get(url)?.clone()),
    put: (url: string, r: Response) => Promise.resolve(void kept.set(url, r)),
    keys: () => Promise.resolve([...kept.keys()]),
    delete: (url: string) => Promise.resolve(kept.delete(url)),
  };
  const self = {
    registration: { scope: APP },
    skipWaiting: () => undefined,
    clients: { claim: () => Promise.resolve() },
    addEventListener: (name: string, handler: Handler) => (handlers[name] = handler),
  };
  // eslint-disable-next-line @typescript-eslint/no-implied-eval, @typescript-eslint/no-unsafe-call
  new Function('self', 'caches', 'fetch', code)(self, { open: () => Promise.resolve(cache) }, network);
});

async function request(url: string, init: { mode?: string; method?: string } = {}) {
  const pending: Promise<unknown>[] = [];
  let answer: Promise<Response> | undefined;
  handlers.fetch?.({
    request: { url, method: 'GET', mode: 'cors', ...init },
    respondWith: (r: Promise<Response>) => (answer = r),
    waitUntil: (p: Promise<unknown>) => pending.push(p),
  });
  const text = answer ? await (await answer).text() : null;
  await Promise.all(pending);
  return text;
}

async function install() {
  let done: Promise<unknown> = Promise.resolve();
  handlers.install?.({ waitUntil: (p: Promise<unknown>) => (done = p) });
  await done;
  network.mockClear();
}

it('serves built files from the device once the site has been opened', async () => {
  await install();
  expect(await request(`${APP}assets/index-A1.js`)).toContain('index-A1.js');
  expect(network).not.toHaveBeenCalled();
});

it('takes the page from the network, and the kept copy only without one', async () => {
  await install();
  network.mockResolvedValueOnce(new Response('new version'));
  expect(await request(APP, { mode: 'navigate' })).toBe('new version');
  network.mockRejectedValue(new TypeError('offline'));
  expect(await request(`${APP}matches`, { mode: 'navigate' })).toBe('new version');
});

it('opens the kept page when the network takes too long', async () => {
  await install();
  vi.useFakeTimers();
  try {
    network.mockReturnValue(new Promise(() => undefined));
    let answer: Promise<Response> | undefined;
    handlers.fetch?.({
      request: { url: APP, method: 'GET', mode: 'navigate' },
      respondWith: (r: Promise<Response>) => (answer = r),
      waitUntil: () => undefined,
    });
    await vi.advanceTimersByTimeAsync(2600);
    expect(await (await answer)?.text()).toContain('index-A1.js');
  } finally {
    vi.useRealTimers();
  }
});

it('leaves the API, the demo, alerts and other sites alone', async () => {
  for (const url of [
    `${APP}api/matches`,
    `${APP}demo/assets/index-A1.js`,
    `${APP}push/`,
    'https://api.example/api/auth/me',
  ])
    expect(await request(url)).toBeNull();
  expect(await request(`${APP}assets/x.js`, { method: 'POST' })).toBeNull();
});
