import { useEffect, useRef, useState } from 'react';
import { useLocation } from 'react-router';

/** How long a page gets to put its own name in the title before it is read out. */
const NAMED_AFTER_MS = 400;

/**
 * Tells someone who cannot see the screen that it changed: the new page's name is read out, and the focus
 * moves to the page itself, so Tab starts there and not at the end of the menu that was just used.
 */
export function PageAnnouncer() {
  const { pathname } = useLocation();
  const first = useRef(pathname);
  const [name, setName] = useState('');
  useEffect(() => {
    // The browser reads the first page out itself.
    if (first.current === pathname) return;
    first.current = '';
    const timer = window.setTimeout(() => {
      setName(document.title.split(' · ')[0] ?? '');
      const main = document.getElementById('main');
      const now = document.activeElement;
      // A page that put the focus somewhere itself, or an open dialog, keeps it.
      if (main && (now === document.body || !main.contains(now)) && !document.querySelector('dialog[open]'))
        main.focus({ preventScroll: true });
    }, NAMED_AFTER_MS);
    return () => window.clearTimeout(timer);
  }, [pathname]);
  return (
    <p aria-live="polite" className="sr-only">
      {name}
    </p>
  );
}
