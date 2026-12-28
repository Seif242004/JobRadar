import {
  useEffect,
  useRef,
  useState,
  type CSSProperties,
  type PointerEvent as ReactPointerEvent,
  type RefObject,
} from 'react';

/**
 * Small motion helpers for the Signal desk pass. Every effect here checks reduced motion first,
 * because CSS media queries cannot stop transforms that script writes inline.
 */

const REDUCE = '(prefers-reduced-motion: reduce)';
const FINE = '(hover: hover) and (pointer: fine)';

function matches(query: string): boolean {
  return typeof window !== 'undefined' && typeof window.matchMedia === 'function'
    ? window.matchMedia(query).matches
    : false;
}

export function prefersReducedMotion(): boolean {
  return matches(REDUCE);
}

/** True when the user has a mouse or trackpad, the only case where hover effects make sense. */
export function hasFinePointer(): boolean {
  return matches(FINE);
}

/**
 * Magnetic button: the element leans a few pixels toward the cursor while it is near, then springs
 * back. Mouse only, and off under reduced motion. `strength` is the share of the offset applied.
 */
export function useMagnetic<T extends HTMLElement>(strength = 0.18, maxPx = 6): RefObject<T | null> {
  const ref = useRef<T>(null);
  useEffect(() => {
    const el = ref.current;
    if (!el || !hasFinePointer() || prefersReducedMotion()) return;
    let frame = 0;
    const move = (e: PointerEvent) => {
      const box = el.getBoundingClientRect();
      const dx = e.clientX - (box.left + box.width / 2);
      const dy = e.clientY - (box.top + box.height / 2);
      const clamp = (v: number) => Math.max(-maxPx, Math.min(maxPx, v * strength));
      cancelAnimationFrame(frame);
      frame = requestAnimationFrame(() => {
        el.style.transform = `translate(${clamp(dx)}px, ${clamp(dy)}px)`;
      });
    };
    const leave = () => {
      cancelAnimationFrame(frame);
      el.style.transform = '';
    };
    el.addEventListener('pointermove', move);
    el.addEventListener('pointerleave', leave);
    return () => {
      cancelAnimationFrame(frame);
      el.removeEventListener('pointermove', move);
      el.removeEventListener('pointerleave', leave);
    };
  }, [strength, maxPx]);
  return ref;
}

/**
 * Velocity tilt: while the page scrolls fast, the element leans by up to `maxDeg` in the direction
 * of travel and settles when scrolling stops. It writes `--tilt` so CSS decides what tilts.
 */
export function useVelocityTilt<T extends HTMLElement>(maxDeg = 1.2): RefObject<T | null> {
  const ref = useRef<T>(null);
  useEffect(() => {
    const el = ref.current;
    if (!el || prefersReducedMotion()) return;
    let lastY = window.scrollY;
    let lastT = performance.now();
    let current = 0;
    let frame = 0;
    const settle = () => {
      current *= 0.85;
      if (Math.abs(current) < 0.02) current = 0;
      el.style.setProperty('--tilt', `${current.toFixed(3)}deg`);
      if (current !== 0) frame = requestAnimationFrame(settle);
    };
    const onScroll = () => {
      const now = performance.now();
      const dt = Math.max(16, now - lastT);
      const velocity = (window.scrollY - lastY) / dt; // px per ms
      lastY = window.scrollY;
      lastT = now;
      // About 3 px/ms is a hard flick; slow reading scrolls stay flat.
      const target = Math.max(-maxDeg, Math.min(maxDeg, (velocity / 3) * maxDeg));
      if (Math.abs(target) > Math.abs(current)) current = target;
      cancelAnimationFrame(frame);
      frame = requestAnimationFrame(settle);
    };
    window.addEventListener('scroll', onScroll, { passive: true });
    return () => {
      cancelAnimationFrame(frame);
      window.removeEventListener('scroll', onScroll);
    };
  }, [maxDeg]);
  return ref;
}

/**
 * Hold to confirm: `progress` runs 0 to 1 while the pointer or Space/Enter is held, and `onConfirm`
 * fires when it reaches 1. Letting go early drains it. Under reduced motion it still takes the same
 * time, because the hold is the safety step, not decoration.
 */
export function useHoldToConfirm(onConfirm: () => void, holdMs = 900) {
  const [progress, setProgress] = useState(0);
  const start = useRef<number | null>(null);
  const frame = useRef(0);
  const done = useRef(false);
  const confirm = useRef(onConfirm);
  useEffect(() => {
    confirm.current = onConfirm;
  }, [onConfirm]);

  const tick = () => {
    if (start.current === null) return;
    const p = Math.min(1, (performance.now() - start.current) / holdMs);
    setProgress(p);
    if (p >= 1) {
      start.current = null;
      done.current = true;
      confirm.current();
      return;
    }
    frame.current = requestAnimationFrame(tick);
  };
  const begin = () => {
    if (start.current !== null) return;
    done.current = false;
    start.current = performance.now();
    frame.current = requestAnimationFrame(tick);
  };
  const cancel = () => {
    cancelAnimationFrame(frame.current);
    start.current = null;
    if (!done.current) setProgress(0);
  };
  const reset = () => {
    done.current = false;
    setProgress(0);
  };
  useEffect(() => () => cancelAnimationFrame(frame.current), []);
  return { progress, begin, cancel, reset };
}

/**
 * Progress for work with no real percentage (a CV being tailored): it creeps toward 90% while
 * `active`, jumps to 100% when the work ends, then clears. It shows that something is moving
 * without claiming a precise figure.
 */
export function useWorkProgress(active: boolean): number | undefined {
  const [progress, setProgress] = useState<number | undefined>(undefined);
  useEffect(() => {
    if (active) {
      setProgress(0.04);
      const timer = window.setInterval(() => {
        setProgress((p) => (p === undefined ? 0.04 : p + (0.9 - p) * 0.05));
      }, 300);
      return () => {
        window.clearInterval(timer);
      };
    }
    setProgress((p) => (p === undefined ? undefined : 1));
    const clear = window.setTimeout(() => {
      setProgress(undefined);
    }, 600);
    return () => {
      window.clearTimeout(clear);
    };
  }, [active]);
  return progress;
}

/**
 * When the user last opened a page, read once per mount and updated as they leave, so "new since
 * you last looked" counts what arrived between visits.
 */
export function useLastVisit(key: string): number | null {
  const [previous] = useState<number | null>(() => {
    try {
      const raw = window.localStorage.getItem(`jr.lastVisit.${key}`);
      return raw ? Number(raw) : null;
    } catch {
      return null;
    }
  });
  useEffect(() => {
    const save = () => {
      try {
        window.localStorage.setItem(`jr.lastVisit.${key}`, String(Date.now()));
      } catch {
        // Private mode can refuse storage; the line then just says "first look".
      }
    };
    window.addEventListener('pagehide', save);
    return () => {
      save();
      window.removeEventListener('pagehide', save);
    };
  }, [key]);
  return previous;
}

/**
 * Drag a bottom sheet by its handle. Pulling down follows the finger and closes past 80px; pushing
 * up past the top resists (rubber band) and springs back, so the edge feels physical.
 */
export function useSheetDrag(onClose: () => void) {
  const [offset, setOffset] = useState(0);
  const [dragging, setDragging] = useState(false);
  const startY = useRef<number | null>(null);
  const handlers = {
    onPointerDown: (e: ReactPointerEvent<HTMLElement>) => {
      // A button on the bar is for pressing: capturing the pointer would take its click away.
      if ((e.target as Element).closest('button, a')) return;
      startY.current = e.clientY;
      setDragging(true);
      e.currentTarget.setPointerCapture(e.pointerId);
    },
    onPointerMove: (e: ReactPointerEvent<HTMLElement>) => {
      if (startY.current === null) return;
      const dy = e.clientY - startY.current;
      // Downward moves 1:1; upward moves shrink with distance, the iOS-style rubber band.
      setOffset(dy >= 0 ? dy : -Math.sqrt(-dy) * 2.5);
    },
    onPointerUp: () => {
      if (startY.current === null) return;
      startY.current = null;
      setDragging(false);
      if (offset > 80) onClose();
      setOffset(0);
    },
    onPointerCancel: () => {
      startY.current = null;
      setDragging(false);
      setOffset(0);
    },
  };
  const style: CSSProperties = {
    transform: offset ? `translateY(${offset}px)` : undefined,
    transition: dragging ? 'none' : 'transform 260ms var(--ease-spring)',
  };
  return { handlers, style };
}
