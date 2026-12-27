import { useSyncExternalStore } from 'react';
import { session } from '@/lib/http/session';

/**
 * The jobs a person has already opened, so a list can mark them and nobody reads the same one twice.
 * Kept in this browser only: it is a reading aid, not something worth a request or a database row.
 */
const KEY = 'jobradar.opened';
/** The newest ones are enough: older jobs have left the lists by then. */
const MAX = 400;

const listeners = new Set<() => void>();
let cached: { raw: string | null; ids: ReadonlySet<string> } = { raw: null, ids: new Set() };

function read(): ReadonlySet<string> {
  let raw: string | null = null;
  try {
    raw = localStorage.getItem(KEY);
  } catch {
    return cached.ids;
  }
  if (raw !== cached.raw) {
    let ids: string[] = [];
    try {
      const parsed: unknown = JSON.parse(raw ?? '[]');
      if (Array.isArray(parsed)) ids = parsed.filter((id): id is string => typeof id === 'string');
    } catch {
      /* damaged: start again */
    }
    cached = { raw, ids: new Set(ids) };
  }
  return cached.ids;
}

function write(ids: string[]) {
  try {
    if (ids.length) localStorage.setItem(KEY, JSON.stringify(ids));
    else localStorage.removeItem(KEY);
  } catch {
    /* full or blocked storage: the lists just show no mark */
  }
  listeners.forEach((l) => {
    l();
  });
}

export function markOpened(postingId: string) {
  const ids = [...read()].filter((id) => id !== postingId);
  write([...ids, postingId].slice(-MAX));
}

// The next person to use this browser starts without the last one's marks.
session.subscribe(() => {
  if (!session.refreshToken && read().size > 0) write([]);
});

/** The ids opened so far; a list re-renders when one is added. */
export function useOpened(): ReadonlySet<string> {
  return useSyncExternalStore(
    (onChange) => {
      listeners.add(onChange);
      return () => {
        listeners.delete(onChange);
      };
    },
    read,
    read,
  );
}
