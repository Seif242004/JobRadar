import {
  dehydrate,
  hydrate,
  type DehydratedState,
  type Query,
  type QueryClient,
} from '@tanstack/react-query';
import { session } from '@/lib/http/session';

/**
 * Keeps the lists a person looked at last in this browser, so the app opens with them at once and
 * refreshes behind them, instead of showing empty boxes while a small server answers.
 *
 * Only what the main screens list is kept, never CV text, chats or e-mail drafts. It goes away on
 * sign-out, after a week, and whenever a new version of the site is published (the stored shape may
 * have changed by then).
 */
const KEY = 'jobradar.lastSeen';
const MAX_AGE_MS = 7 * 24 * 60 * 60_000;
const SAVE_DELAY_MS = 1_500;
/** Filtered match lists pile up quickly; the ones opened last are enough. */
const MAX_LISTS = 3;

/** This file's URL carries the build's content hash, so every published version has its own mark. */
const BUILD = import.meta.url;

interface Stored {
  build: string;
  savedAt: number;
  state: DehydratedState;
}

const isFilteredList = (key: readonly unknown[]) => key[0] === 'matches' && key[1] === 'list';

/** The queries behind the first look at each main screen. */
export function isKept(key: readonly unknown[]): boolean {
  const [area, kind] = key;
  if (area === 'me' || area === 'sources') return true;
  if (area === 'profile') return key.length === 1;
  if (area === 'matches') return kind !== 'detail';
  if (area === 'applications') return kind === 'list' || kind === 'stats' || kind === 'follow-ups';
  return area === 'notifications' && kind === 'list';
}

/** `ageMinutes` was counted when the server answered; add the time that has passed since. */
export function addAge(value: unknown, minutes: number): unknown {
  if (Array.isArray(value)) return value.map((v) => addAge(v, minutes));
  if (value === null || typeof value !== 'object') return value;
  return Object.fromEntries(
    Object.entries(value).map(([k, v]) => [
      k,
      k === 'ageMinutes' && typeof v === 'number' ? v + minutes : addAge(v, minutes),
    ]),
  );
}

export function forgetLastSeen() {
  try {
    localStorage.removeItem(KEY);
  } catch {
    /* no storage: nothing was kept either */
  }
}

/** Puts the kept lists back; they count as old, so every screen still asks the server on opening. */
export function restoreLastSeen(client: QueryClient, now = Date.now()) {
  try {
    const raw = localStorage.getItem(KEY);
    if (!raw) return;
    const stored = JSON.parse(raw) as Stored;
    if (!session.refreshToken || stored.build !== BUILD || now - stored.savedAt > MAX_AGE_MS) {
      forgetLastSeen();
      return;
    }
    hydrate(client, stored.state);
    for (const query of client.getQueryCache().getAll()) {
      const { data, dataUpdatedAt } = query.state;
      const minutes = Math.floor((now - dataUpdatedAt) / 60_000);
      if (query.queryKey[0] !== 'matches' || minutes < 1) continue;
      client.setQueryData(query.queryKey, addAge(data, minutes), { updatedAt: dataUpdatedAt });
    }
  } catch {
    // Damaged or from another shape: start empty, as on a first visit.
    forgetLastSeen();
  }
}

export function saveLastSeen(client: QueryClient, now = Date.now()) {
  if (!session.refreshToken) return;
  const lists = client
    .getQueryCache()
    .getAll()
    .filter((q) => isFilteredList(q.queryKey))
    .sort((a, b) => b.state.dataUpdatedAt - a.state.dataUpdatedAt)
    .slice(0, MAX_LISTS);
  const keep = (query: Query) =>
    query.state.data !== undefined &&
    isKept(query.queryKey) &&
    (!isFilteredList(query.queryKey) || lists.includes(query));
  const stored: Stored = {
    build: BUILD,
    savedAt: now,
    state: dehydrate(client, { shouldDehydrateQuery: keep, shouldDehydrateMutation: () => false }),
  };
  try {
    localStorage.setItem(KEY, JSON.stringify(stored));
  } catch {
    // Full or blocked storage: the next visit simply waits for the server.
    forgetLastSeen();
  }
}

/** Saves shortly after each answer, and forgets everything on sign-out. Returns a function that stops it. */
export function keepLastSeen(client: QueryClient): () => void {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const save = () => {
    clearTimeout(timer);
    timer = undefined;
    saveLastSeen(client);
  };
  const stopCache = client.getQueryCache().subscribe((event) => {
    if (
      event.type !== 'updated' ||
      event.action.type !== 'success' ||
      !isKept(event.query.queryKey as readonly unknown[])
    )
      return;
    timer ??= setTimeout(save, SAVE_DELAY_MS);
  });
  const stopSession = session.subscribe(() => {
    if (session.refreshToken) return;
    clearTimeout(timer);
    timer = undefined;
    forgetLastSeen();
  });
  // A phone may never come back to a page it hides.
  const onHide = () => {
    if (timer !== undefined) save();
  };
  window.addEventListener('pagehide', onHide);
  return () => {
    clearTimeout(timer);
    stopCache();
    stopSession();
    window.removeEventListener('pagehide', onHide);
  };
}
