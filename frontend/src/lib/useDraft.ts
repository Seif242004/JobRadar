import { useEffect, useState } from 'react';

/**
 * State mirrored to sessionStorage, so a half-filled form survives a reload or a detour
 * (e.g. into the copilot during onboarding) without writing to the server early.
 */
export function useDraft<T>(
  key: string,
  initial: () => T,
): [T, (value: T | ((prev: T) => T)) => void, () => void] {
  const storageKey = `jobradar.draft.${key}`;
  const [value, setValue] = useState<T>(() => {
    try {
      const raw = sessionStorage.getItem(storageKey);
      if (raw) return JSON.parse(raw) as T;
    } catch {
      /* ignore corrupt drafts */
    }
    return initial();
  });
  useEffect(() => {
    try {
      sessionStorage.setItem(storageKey, JSON.stringify(value));
    } catch {
      /* storage full or unavailable */
    }
  }, [storageKey, value]);
  const clear = () => {
    sessionStorage.removeItem(storageKey);
  };
  return [value, setValue, clear];
}

export const splitList = (text: string) =>
  text
    .split(/[,\n]/)
    .map((s) => s.trim())
    .filter(Boolean);
