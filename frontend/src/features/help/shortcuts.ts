import { useEffect, useRef } from 'react';
import { useNavigate } from 'react-router';

/** Two-key "go to" shortcuts (press g, then the letter) and single keys. Shown on the Help page. */
export const GO_TO: { key: string; to: string; label: string }[] = [
  { key: 'r', to: '/', label: 'Radar' },
  { key: 'm', to: '/matches', label: 'Matches' },
  { key: 'a', to: '/applications', label: 'Applications' },
  { key: 'c', to: '/cv', label: 'CV studio' },
  { key: 'k', to: '/copilot', label: 'Copilot' },
  { key: 's', to: '/settings', label: 'Settings' },
];

export const SINGLE: { key: string; to: string; label: string }[] = [
  { key: 'n', to: '/share', label: 'Add a job' },
  { key: '?', to: '/help', label: 'Help' },
];

/** On a list of jobs and on a job's page. */
export const ON_JOBS: { key: string; label: string }[] = [
  { key: 'j', label: 'Next job' },
  { key: 'k', label: 'Previous job' },
  { key: 's', label: 'Save, or take a save back' },
  { key: 'x', label: 'Hide' },
  { key: '/', label: 'Search the list' },
];

/** How long the second key of "g then a letter" is waited for. */
const GO_WITHIN_MS = 1200;

/** True when the key press belongs to a text field, so shortcuts must stay out of the way. */
export function isTyping(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false;
  if (target.isContentEditable) return true;
  return ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName);
}

/** A letter pressed in front of a dialog must not leave the page behind it. */
export const dialogOpen = () =>
  document.querySelector('dialog[open], [role="dialog"][aria-modal="true"]') !== null;

/**
 * Single keys that work on one page. A letter that follows g belongs to "go to", and one with no meaning at
 * the moment (no job is picked) is left alone.
 */
export function useKeys(keys: Record<string, () => void>) {
  const latest = useRef(keys);
  useEffect(() => {
    latest.current = keys;
  });
  useEffect(() => {
    let lastG = 0;
    const onKey = (e: KeyboardEvent) => {
      if (e.metaKey || e.ctrlKey || e.altKey || isTyping(e.target) || dialogOpen()) return;
      const afterG = Date.now() - lastG < GO_WITHIN_MS;
      lastG = e.key === 'g' ? Date.now() : 0;
      if (afterG || e.key === 'g') return;
      const run = latest.current[e.key];
      if (!run) return;
      e.preventDefault();
      run();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, []);
}

/** Keyboard shortcuts for frequent users (Nielsen #7, flexibility and efficiency of use). */
export function useShortcuts(enabled: boolean) {
  const navigate = useNavigate();
  useEffect(() => {
    if (!enabled) return;
    let pendingG = 0;
    const onKey = (e: KeyboardEvent) => {
      if (e.metaKey || e.ctrlKey || e.altKey || isTyping(e.target) || dialogOpen()) return;
      if (pendingG && Date.now() - pendingG < GO_WITHIN_MS) {
        pendingG = 0;
        const hit = GO_TO.find((s) => s.key === e.key.toLowerCase());
        if (hit) {
          e.preventDefault();
          void navigate(hit.to);
        }
        return;
      }
      if (e.key === 'g') {
        pendingG = Date.now();
        return;
      }
      const hit = SINGLE.find((s) => s.key === e.key);
      if (hit) {
        e.preventDefault();
        void navigate(hit.to);
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [enabled, navigate]);
}
