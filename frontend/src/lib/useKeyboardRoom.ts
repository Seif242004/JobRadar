import { useEffect, type RefObject } from 'react';

/** Less than this is the browser's own toolbar, not a keyboard. */
const KEYBOARD_MIN = 140;

/** What the on-screen keyboard leaves of the screen, or null while there is none. */
export function roomAboveKeyboard(
  innerHeight: number,
  visual: Pick<VisualViewport, 'height' | 'offsetTop' | 'scale'> | null | undefined,
): { top: number; height: number } | null {
  if (!visual || visual.scale > 1.01 || innerHeight - visual.height < KEYBOARD_MIN) return null;
  return { top: Math.round(visual.offsetTop), height: Math.round(visual.height) };
}

/**
 * An iPhone lays its keyboard over the page and tells only the visual viewport. While it is up, `data-keyboard`
 * on the window says so, with the room that is left in `--room-top` and `--room-h` (used by .window), and the
 * field being typed in is kept in sight.
 */
export function useKeyboardRoom(ref: RefObject<HTMLElement | null>, enabled: boolean) {
  useEffect(() => {
    const el = ref.current;
    const visual = window.visualViewport;
    if (!enabled || !el || !visual) return;
    let frame = 0;
    const update = () => {
      cancelAnimationFrame(frame);
      frame = requestAnimationFrame(() => {
        const room = roomAboveKeyboard(window.innerHeight, visual);
        const opened = room !== null && el.dataset.keyboard === undefined;
        if (!room) {
          delete el.dataset.keyboard;
          return;
        }
        el.dataset.keyboard = '';
        el.style.setProperty('--room-top', `${room.top}px`);
        el.style.setProperty('--room-h', `${room.height}px`);
        const field = document.activeElement;
        if (opened && field && el.contains(field)) field.scrollIntoView({ block: 'nearest' });
      });
    };
    update();
    visual.addEventListener('resize', update);
    visual.addEventListener('scroll', update);
    return () => {
      visual.removeEventListener('resize', update);
      visual.removeEventListener('scroll', update);
      cancelAnimationFrame(frame);
      delete el.dataset.keyboard;
    };
  }, [ref, enabled]);
}
