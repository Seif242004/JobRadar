import { useSyncExternalStore } from 'react';

/** A search the person keeps: what its chip says, and the address part that brings it back. */
export interface SavedFilter {
  name: string;
  query: string;
}

const KEY = 'jobradar.filters.v1';
/** More than a strip can show would hide the ones that matter. */
const MOST = 8;
const NONE: SavedFilter[] = [];
const listeners = new Set<() => void>();
let raw: string | null = null;
let parsed: SavedFilter[] = NONE;

function read(): SavedFilter[] {
  let now: string | null = null;
  try {
    now = localStorage.getItem(KEY);
  } catch {
    // Private mode can refuse storage.
  }
  if (now === raw) return parsed;
  raw = now;
  try {
    const list: unknown = JSON.parse(now ?? '[]');
    parsed = Array.isArray(list)
      ? list.filter(
          (f): f is SavedFilter =>
            typeof f === 'object' &&
            f !== null &&
            typeof (f as SavedFilter).name === 'string' &&
            typeof (f as SavedFilter).query === 'string',
        )
      : NONE;
  } catch {
    parsed = NONE;
  }
  return parsed;
}

function write(list: SavedFilter[]) {
  try {
    if (list.length) localStorage.setItem(KEY, JSON.stringify(list));
    else localStorage.removeItem(KEY);
  } catch {
    return;
  }
  listeners.forEach((l) => {
    l();
  });
}

/** The filters in an address, always in the same order, so the same search is found again. The tab stays out. */
export function filterQuery(params: URLSearchParams, keys: readonly string[]): string {
  const kept = new URLSearchParams();
  for (const k of [...keys].sort()) {
    const v = params.get(k);
    if (v) kept.set(k, v);
  }
  return kept.toString();
}

export const saveFilter = (filter: SavedFilter) => {
  write([filter, ...read().filter((f) => f.query !== filter.query)].slice(0, MOST));
};
export const forgetFilter = (query: string) => {
  write(read().filter((f) => f.query !== query));
};
/** On a shared phone the next person must not see what this one looks for. */
export const clearSavedFilters = () => {
  write([]);
};

export const useSavedFilters = () =>
  useSyncExternalStore((l) => {
    listeners.add(l);
    return () => listeners.delete(l);
  }, read);
