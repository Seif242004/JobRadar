import { useEffect } from 'react';

/** More than this and the gap is the on-screen keyboard, which the bar should not ride above. */
const KEYBOARD_GAP = 140;

/**
 * How far the bottom of what you can see sits above the bottom of the page's layout box, in px.
 * Chrome on iPhone draws its own toolbar over the bottom of the layout viewport, so a bar pinned
 * with `bottom: 0` lands underneath it until the page is scrolled or zoomed. The visual viewport
 * knows where the visible area really ends.
 */
export function viewportLift(
  innerHeight: number,
  visual: Pick<VisualViewport, 'height' | 'offsetTop' | 'scale'> | null | undefined,
): number {
  // Zoomed in by the person: the bar belongs to the page then, as everywhere else.
  if (!visual || visual.scale > 1.01) return 0;
  const gap = Math.round(innerHeight - (visual.height + visual.offsetTop));
  return gap > 0 && gap < KEYBOARD_GAP ? gap : 0;
}

/**
 * Keeps `--vv-lift` on the root set to {@link viewportLift}, so the bottom bar and the bars that
 * stick above it stay above the browser's own toolbar.
 */
export function useViewportLift(enabled = true) {
  useEffect(() => {
    const root = document.documentElement;
    const visual = window.visualViewport;
    if (!enabled || !visual) return;
    let frame = 0;
    const update = () => {
      if (frame) return;
      frame = window.requestAnimationFrame(() => {
        frame = 0;
        const lift = viewportLift(window.innerHeight, visual);
        if (lift > 0) root.style.setProperty('--vv-lift', `${lift}px`);
        else root.style.removeProperty('--vv-lift');
      });
    };
    update();
    visual.addEventListener('resize', update);
    visual.addEventListener('scroll', update);
    window.addEventListener('resize', update);
    return () => {
      visual.removeEventListener('resize', update);
      visual.removeEventListener('scroll', update);
      window.removeEventListener('resize', update);
      if (frame) window.cancelAnimationFrame(frame);
      root.style.removeProperty('--vv-lift');
    };
  }, [enabled]);
}
