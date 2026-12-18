import { useEffect, useRef, useState } from 'react';
import { buzz } from './haptics';

/** How far the finger has to pull, in px, before letting go refreshes. */
export const PULL_TRIGGER = 72;

export interface PullState {
  /** How far the indicator has come down, in px, already damped. */
  distance: number;
  /** The pull has gone far enough that letting go will refresh. */
  armed: boolean;
  refreshing: boolean;
}

/**
 * Pull down at the top of the page to refresh, as in every phone feed. Only touch starts it, and
 * only when the page is already scrolled to the very top, so it never fights normal scrolling.
 * The pull is damped (half speed, slowing further out) so it feels like stretching, not dragging.
 */
export function usePullToRefresh(onRefresh: () => Promise<unknown>, enabled = true): PullState {
  const [state, setState] = useState<PullState>({ distance: 0, armed: false, refreshing: false });
  const refresh = useRef(onRefresh);
  useEffect(() => {
    refresh.current = onRefresh;
  }, [onRefresh]);

  useEffect(() => {
    if (!enabled) return;
    let startY: number | null = null;
    let startX = 0;
    let distance = 0;
    let armed = false;
    let busy = false;

    const reset = () => {
      startY = null;
      distance = 0;
      armed = false;
    };
    const onStart = (e: TouchEvent) => {
      const touch = e.touches[0];
      if (busy || e.touches.length !== 1 || !touch || window.scrollY > 0) return;
      // A pull that starts inside a sheet, a dialog or a sideways strip belongs to that element.
      const target = e.target instanceof Element ? e.target : null;
      if (target?.closest('[role="dialog"], dialog, [data-no-pull]')) return;
      startY = touch.clientY;
      startX = touch.clientX;
    };
    const onMove = (e: TouchEvent) => {
      const touch = e.touches[0];
      if (startY === null || !touch) return;
      const dy = touch.clientY - startY;
      const dx = touch.clientX - startX;
      // Sideways first means a swipe on a card; upward means a normal scroll.
      if (distance === 0 && (dy <= 0 || Math.abs(dx) > Math.abs(dy))) {
        reset();
        return;
      }
      distance = Math.min(140, dy * 0.5 - Math.max(0, dy * 0.5 - PULL_TRIGGER) * 0.4);
      const nowArmed = distance >= PULL_TRIGGER;
      if (nowArmed && !armed) buzz(8);
      armed = nowArmed;
      setState({ distance, armed, refreshing: false });
    };
    const onEnd = () => {
      if (startY === null) return;
      const go = armed;
      reset();
      if (!go) {
        setState({ distance: 0, armed: false, refreshing: false });
        return;
      }
      busy = true;
      setState({ distance: PULL_TRIGGER * 0.75, armed: true, refreshing: true });
      // Hold the spinner at least a moment, so a fast answer still reads as "refreshed".
      const minimum = new Promise((r) => window.setTimeout(r, 450));
      void Promise.allSettled([refresh.current(), minimum]).then(() => {
        busy = false;
        setState({ distance: 0, armed: false, refreshing: false });
      });
    };
    window.addEventListener('touchstart', onStart, { passive: true });
    window.addEventListener('touchmove', onMove, { passive: true });
    window.addEventListener('touchend', onEnd);
    window.addEventListener('touchcancel', onEnd);
    return () => {
      window.removeEventListener('touchstart', onStart);
      window.removeEventListener('touchmove', onMove);
      window.removeEventListener('touchend', onEnd);
      window.removeEventListener('touchcancel', onEnd);
    };
  }, [enabled]);
  return state;
}
