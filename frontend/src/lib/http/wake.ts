/**
 * The free deploy's API sleeps when nobody uses it and needs a few minutes to start again. While it
 * starts, its placeholder answers every request with a 503 carrying `X-JobRadar-Starting: true`.
 * fetchAwake() waits through those answers instead of failing, and this store tells the UI that the
 * server is waking so it can say so once, instead of showing errors on every screen.
 */

type Listener = () => void;

/** Long enough for a cold start on Render's free CPU; after this the 503 reaches the caller. */
export const WAKE_LIMIT_MS = 10 * 60_000;
const RETRY_MIN_MS = 3_000;
const RETRY_MAX_MS = 15_000;

let waiting = 0;
let wakingSince: number | null = null;
const listeners = new Set<Listener>();

function emit() {
  listeners.forEach((l) => {
    l();
  });
}

export const wakeState = {
  /** When the current wake-up started (ms since epoch), or null when the server is answering. */
  get wakingSince(): number | null {
    return wakingSince;
  },
  subscribe(listener: Listener): () => void {
    listeners.add(listener);
    return () => listeners.delete(listener);
  },
};

function begin() {
  waiting += 1;
  if (wakingSince === null) {
    wakingSince = Date.now();
    emit();
  }
}

function end() {
  waiting = Math.max(0, waiting - 1);
  if (waiting === 0 && wakingSince !== null) {
    wakingSince = null;
    emit();
  }
}

export function isStarting(res: Response): boolean {
  return res.status === 503 && res.headers.get('X-JobRadar-Starting') === 'true';
}

function delayFor(res: Response): number {
  const seconds = Number(res.headers.get('Retry-After'));
  const ms = Number.isFinite(seconds) && seconds > 0 ? seconds * 1000 : RETRY_MIN_MS;
  return Math.min(RETRY_MAX_MS, Math.max(RETRY_MIN_MS, ms));
}

function sleep(ms: number, signal?: AbortSignal | null): Promise<void> {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(signal.reason as Error);
      return;
    }
    const timer = setTimeout(resolve, ms);
    signal?.addEventListener(
      'abort',
      () => {
        clearTimeout(timer);
        reject(signal.reason as Error);
      },
      { once: true },
    );
  });
}

/** fetch(), but a "starting" 503 is retried until the server is up or WAKE_LIMIT_MS has passed. */
export async function fetchAwake(
  url: string,
  init: RequestInit = {},
  now: () => number = Date.now,
  wait: (ms: number, signal?: AbortSignal | null) => Promise<void> = sleep,
): Promise<Response> {
  const deadline = now() + WAKE_LIMIT_MS;
  let res = await fetch(url, init);
  if (!isStarting(res)) return res;
  begin();
  try {
    while (isStarting(res) && now() < deadline) {
      await wait(delayFor(res), init.signal);
      res = await fetch(url, init);
    }
    return res;
  } finally {
    end();
  }
}
