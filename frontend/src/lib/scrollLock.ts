let locks = 0;
let undo: (() => void) | null = null;

/**
 * Keeps the page behind a window still. It has to be the root: it clips sideways (index.css), so the browser
 * no longer passes the body's overflow on to the page. The scrollbar's room is kept, so nothing shifts.
 */
export function lockScroll(): () => void {
  locks += 1;
  if (locks === 1) {
    const root = document.documentElement;
    const before = { overflow: root.style.overflow, padding: root.style.paddingRight };
    const bar = window.innerWidth - root.clientWidth;
    root.style.overflow = 'hidden';
    if (bar > 0 && root.clientWidth > 0) root.style.paddingRight = `${bar}px`;
    undo = () => {
      root.style.overflow = before.overflow;
      root.style.paddingRight = before.padding;
    };
  }
  let released = false;
  return () => {
    if (released) return;
    released = true;
    locks -= 1;
    if (locks === 0) {
      undo?.();
      undo = null;
    }
  };
}
