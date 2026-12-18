/**
 * A short buzz to confirm a tap, like the click a native app gives when you save something.
 * Only Android browsers vibrate; everywhere else this does nothing, so callers never check.
 */
export function buzz(pattern: number | number[] = 10): void {
  if (typeof navigator === 'undefined' || typeof navigator.vibrate !== 'function') return;
  // A reduced-motion setting often means the person wants less sensory noise too.
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
  try {
    navigator.vibrate(pattern);
  } catch {
    // Some browsers throw before the first user gesture; a missed buzz is harmless.
  }
}
