import { useEffect, useState } from 'react';

/**
 * True while the page is scrolling down, false once it scrolls back up or reaches the top. Phone
 * apps (Instagram, LinkedIn) tuck the bottom bar away while you read and bring it back the moment
 * you scroll up, which gives the list the whole screen without hiding the way out.
 */
export function useHideOnScroll(enabled = true, threshold = 12): boolean {
  const [hidden, setHidden] = useState(false);
  useEffect(() => {
    if (!enabled) {
      setHidden(false);
      return;
    }
    let last = window.scrollY;
    let frame = 0;
    const onScroll = () => {
      if (frame) return;
      frame = window.requestAnimationFrame(() => {
        frame = 0;
        const y = window.scrollY;
        // Near the top, and at the very bottom of the page, the bar always shows.
        const atBottom = window.innerHeight + y >= document.documentElement.scrollHeight - 4;
        if (y < 64 || atBottom) setHidden(false);
        else if (y - last > threshold) setHidden(true);
        else if (last - y > threshold) setHidden(false);
        else return;
        last = y;
      });
    };
    window.addEventListener('scroll', onScroll, { passive: true });
    return () => {
      window.removeEventListener('scroll', onScroll);
      if (frame) window.cancelAnimationFrame(frame);
    };
  }, [enabled, threshold]);
  return hidden;
}
