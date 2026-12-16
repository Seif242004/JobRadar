import { useEffect, useSyncExternalStore } from 'react';

/**
 * Whether the first-run tour is showing. Kept outside React so Help can restart it and the
 * shell can show it without prop drilling. "Done" is remembered per browser, never per account,
 * because the tour is about this screen, not about the person's data.
 */
export const TOUR_KEY = 'jobradar.tour.v1';
const listeners = new Set<() => void>();
let open = false;

function emit() {
  listeners.forEach((l) => {
    l();
  });
}

export function tourDone(): boolean {
  try {
    return localStorage.getItem(TOUR_KEY) === 'done';
  } catch {
    return true; // storage blocked: never nag
  }
}

export function startTour() {
  open = true;
  emit();
}

export function endTour() {
  open = false;
  try {
    localStorage.setItem(TOUR_KEY, 'done');
  } catch {
    /* storage blocked: the tour simply shows again next time */
  }
  emit();
}

export function useTourOpen(): boolean {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => open,
    () => false,
  );
}

/** Starts the tour once for a first-time visitor. */
export function useFirstRunTour(enabled: boolean) {
  useEffect(() => {
    if (enabled && !tourDone()) startTour();
  }, [enabled]);
}
