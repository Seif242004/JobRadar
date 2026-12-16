import { useCallback, useSyncExternalStore } from 'react';
import { resumeSchema, type Resume } from './model';

/** Where the CV is kept in this browser. Bump the suffix if the shape ever changes incompatibly. */
export const RESUME_KEY = 'jobradar.resume.v1';
const CHANGE_EVENT = 'jobradar:resume';

let cachedRaw: string | null | undefined;
let cachedValue: Resume | null = null;

/** Reads and validates the stored CV. Anything unreadable counts as no CV rather than a crash. */
export function loadResume(): Resume | null {
  let raw: string | null;
  try {
    raw = window.localStorage.getItem(RESUME_KEY);
  } catch {
    return null;
  }
  if (raw === cachedRaw) return cachedValue;
  cachedRaw = raw;
  if (!raw) {
    cachedValue = null;
    return null;
  }
  try {
    const parsed = resumeSchema.safeParse(JSON.parse(raw));
    cachedValue = parsed.success ? parsed.data : null;
  } catch {
    cachedValue = null;
  }
  return cachedValue;
}

/** Saves the CV and tells every open view (this tab and others) that it changed. */
export function saveResume(resume: Resume | null): boolean {
  try {
    if (resume) {
      window.localStorage.setItem(
        RESUME_KEY,
        JSON.stringify({ ...resume, updatedAt: new Date().toISOString() }),
      );
    } else {
      window.localStorage.removeItem(RESUME_KEY);
    }
  } catch {
    // Private mode or a full quota: the editor keeps working on what is in memory.
    return false;
  }
  window.dispatchEvent(new Event(CHANGE_EVENT));
  return true;
}

function subscribe(onChange: () => void) {
  const onStorage = (e: StorageEvent) => {
    if (e.key === RESUME_KEY) onChange();
  };
  window.addEventListener(CHANGE_EVENT, onChange);
  window.addEventListener('storage', onStorage);
  return () => {
    window.removeEventListener(CHANGE_EVENT, onChange);
    window.removeEventListener('storage', onStorage);
  };
}

/** The stored CV and a setter. Every component using it sees the same value. */
export function useResume(): [Resume | null, (next: Resume | null) => boolean] {
  const value = useSyncExternalStore(subscribe, loadResume, () => null);
  const set = useCallback((next: Resume | null) => saveResume(next), []);
  return [value, set];
}
