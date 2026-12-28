import { useCallback, useId, useLayoutEffect, useRef, type ReactNode } from 'react';
import { flushSync } from 'react-dom';
import { en } from '@/i18n/en';
import { cn } from '@/lib/cn';
import { prefersReducedMotion, useSheetDrag } from '@/lib/motion';
import { lockScroll } from '@/lib/scrollLock';
import { useKeyboardRoom } from '@/lib/useKeyboardRoom';
import { useMediaQuery } from '@/lib/useMediaQuery';
import { Icon } from './Icon';
import { hostMessages } from './messageHost';

interface DialogProps {
  open: boolean;
  onClose: () => void;
  title: string;
  children: ReactNode;
  footer?: ReactNode;
  /**
   * Room for a document or a piece of work (a CV page, a letter) instead of a short message: wider on a
   * computer, and as tall as the screen allows on a phone, so it doesn't jump as its content changes.
   */
  wide?: boolean;
}

/**
 * The app's one window, built on the native <dialog>: showModal() gives the focus trap, Escape, inert
 * background and top layer for free. On a computer it is a card in the middle; on a phone it is a sheet that
 * rises from the bottom edge to edge, stays clear of the clock and the home bar, shrinks to what the keyboard
 * leaves, and closes by its X, a pull down on its top, or a tap above it.
 *
 * Focus starts on `[data-autofocus]` if there is one, else on the title, and returns to the opener.
 */
export function Dialog({ open, onClose, title, children, footer, wide = false }: DialogProps) {
  const ref = useRef<HTMLDialogElement>(null);
  const foot = useRef<HTMLDivElement>(null);
  const titleId = useId();
  const opener = useRef<Element | null>(null);
  const phone = useMediaQuery('(width < 48rem)');

  /** Slides the sheet away before it closes; everywhere else it simply closes. */
  const leaving = useRef(false);
  const leave = useCallback(() => {
    const el = ref.current;
    if (leaving.current) return;
    if (!phone || !el || typeof el.animate !== 'function' || prefersReducedMotion()) {
      onClose();
      return;
    }
    leaving.current = true;
    const from = el.style.transform || 'translateY(0)';
    const slide = el.animate([{ transform: from }, { transform: 'translateY(100%)' }], {
      duration: 190,
      easing: 'cubic-bezier(0.4, 0, 1, 1)',
      fill: 'forwards',
    });
    const done = () => {
      flushSync(onClose);
      leaving.current = false;
      slide.cancel();
    };
    slide.finished.then(done, done);
  }, [onClose, phone]);
  const drag = useSheetDrag(leave);

  useLayoutEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) {
      opener.current = document.activeElement;
      // jsdom lacks showModal; fall back to the open attribute there.
      if (typeof dialog.showModal === 'function') dialog.showModal();
      else dialog.setAttribute('open', '');
      // showModal would pick the X, and an iPhone draws a ring around it.
      const first = dialog.querySelector<HTMLElement>('[data-autofocus]') ?? document.getElementById(titleId);
      first?.focus({ preventScroll: true });
    } else if (!open && dialog.open) {
      if (typeof dialog.close === 'function') dialog.close();
      else dialog.removeAttribute('open');
      if (opener.current instanceof HTMLElement) opener.current.focus({ preventScroll: true });
    }
  }, [open, titleId]);

  // The page behind stays where it was, and messages ("Copied") show in here instead of behind the window.
  useLayoutEffect(() => {
    const dialog = ref.current;
    if (!open || !dialog) return;
    const unlock = lockScroll();
    const giveBack = hostMessages(dialog);
    return () => {
      giveBack();
      unlock();
    };
  }, [open]);
  useKeyboardRoom(ref, open && phone);

  // How tall the buttons are, so a message sits above them.
  const hasFoot = Boolean(footer);
  useLayoutEffect(() => {
    const el = foot.current;
    if (!open || !el || typeof ResizeObserver === 'undefined') return;
    const dialog = ref.current;
    const ro = new ResizeObserver(() => dialog?.style.setProperty('--foot-h', `${el.offsetHeight}px`));
    ro.observe(el);
    return () => {
      ro.disconnect();
      dialog?.style.removeProperty('--foot-h');
    };
  }, [open, hasFoot]);

  return (
    <dialog
      ref={ref}
      aria-labelledby={titleId}
      data-tall={wide || undefined}
      onCancel={(e) => {
        e.preventDefault();
        leave();
      }}
      onClick={(e) => {
        if (e.target === ref.current) leave();
      }}
      style={phone ? drag.style : undefined}
      className={cn(
        'window overflow-hidden border-line-strong bg-surface p-0 text-ink shadow-[var(--shadow-overlay)]',
        wide ? 'md:w-[min(96vw,46rem)]' : 'md:w-[min(92vw,32rem)]',
      )}
    >
      {open && (
        // The title and the buttons stay put; only what is between them scrolls.
        <div className="window-body flex flex-col">
          <div
            className="relative flex shrink-0 items-center justify-between gap-3 px-5 max-md:touch-none max-md:border-b max-md:border-line max-md:pt-5 max-md:pr-3 max-md:pb-2 md:items-start md:pt-5 md:pb-3"
            {...(phone ? drag.handlers : {})}
          >
            <span
              aria-hidden
              className="absolute inset-x-0 top-2 mx-auto h-1 w-10 rounded-full bg-line-strong md:hidden"
            />
            <h2 id={titleId} tabIndex={-1} className="min-w-0 text-lg font-semibold outline-none md:text-xl">
              {title}
            </h2>
            <button
              type="button"
              aria-label={en.app.close}
              title={en.app.close}
              onClick={leave}
              className="press group -my-1 inline-flex size-11 shrink-0 items-center justify-center text-ink-2 hover:text-ink md:-mr-2"
            >
              <span className="flex size-8 items-center justify-center rounded-full bg-raised group-hover:bg-line">
                <Icon name="x" size={16} />
              </span>
            </button>
          </div>
          <div
            data-scroller
            className={cn(
              'min-h-0 flex-1 overflow-y-auto overscroll-contain px-5 text-ink-2 max-md:pt-4 md:pt-1',
              footer ? 'pb-4' : 'pb-[calc(1.25rem+var(--window-safe-b,0px))]',
            )}
          >
            {children}
          </div>
          {footer && (
            <div
              ref={foot}
              // On a phone the buttons share the row evenly; one that needs more room takes its own line.
              className="flex shrink-0 flex-wrap justify-end gap-2 border-t border-line px-5 pt-3 pb-[calc(0.75rem+var(--window-safe-b,0px))] max-md:*:flex-auto"
            >
              {footer}
            </div>
          )}
        </div>
      )}
    </dialog>
  );
}
