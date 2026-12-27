import { useEffect, useRef } from 'react';

/**
 * For a bar of buttons that sits over the bottom of the page (Apply, Save settings): tells the rest of
 * the page how tall it is, so messages show above it instead of on top of its buttons.
 */
export function useActionBar<T extends HTMLElement>(shown: boolean) {
  const ref = useRef<T>(null);
  useEffect(() => {
    const el = ref.current;
    if (!shown || !el || typeof ResizeObserver === 'undefined') return;
    const root = document.documentElement;
    const ro = new ResizeObserver(() => {
      root.style.setProperty('--action-bar-h', `${el.offsetHeight}px`);
    });
    ro.observe(el);
    return () => {
      ro.disconnect();
      root.style.removeProperty('--action-bar-h');
    };
  }, [shown]);
  return ref;
}
