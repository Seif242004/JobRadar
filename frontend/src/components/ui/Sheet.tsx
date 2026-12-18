import { useEffect, useId, useRef, type ReactNode } from 'react';
import { en } from '@/i18n/en';
import { useSheetDrag } from '@/lib/motion';
import { Icon } from './Icon';

interface SheetProps {
  open: boolean;
  onClose: () => void;
  title: string;
  children: ReactNode;
  /** A bar along the bottom, such as "Show 24 jobs". */
  footer?: ReactNode;
}

/**
 * A bottom sheet for phones: it rises from the bottom edge, the page behind dims and stops
 * scrolling, and it closes by dragging the handle down, tapping outside, Escape or the X. Focus
 * moves into it on open and back to whatever opened it on close.
 */
export function Sheet({ open, onClose, title, children, footer }: SheetProps) {
  const panel = useRef<HTMLDivElement>(null);
  const opener = useRef<Element | null>(null);
  const titleId = useId();
  const drag = useSheetDrag(onClose);

  useEffect(() => {
    if (!open) return;
    opener.current = document.activeElement;
    panel.current?.focus();
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
      // Keep Tab inside the sheet while it is open.
      if (e.key === 'Tab' && panel.current) {
        const items = panel.current.querySelectorAll<HTMLElement>(
          'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea, [tabindex]:not([tabindex="-1"])',
        );
        const first = items[0];
        const last = items[items.length - 1];
        if (!first || !last) return;
        if (e.shiftKey && document.activeElement === first) {
          e.preventDefault();
          last.focus();
        } else if (!e.shiftKey && document.activeElement === last) {
          e.preventDefault();
          first.focus();
        }
      }
    };
    document.addEventListener('keydown', onKey);
    const overflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    return () => {
      document.removeEventListener('keydown', onKey);
      document.body.style.overflow = overflow;
      if (opener.current instanceof HTMLElement) opener.current.focus();
    };
  }, [open, onClose]);

  if (!open) return null;
  return (
    <>
      <div aria-hidden className="scrim-in fixed inset-0 z-40 bg-black/40" onClick={onClose} />
      <div
        ref={panel}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        tabIndex={-1}
        style={drag.style}
        className="sheet-in fixed inset-x-0 bottom-0 z-50 flex max-h-[85dvh] flex-col rounded-t-xl border border-b-0 border-line-strong bg-surface pb-[env(safe-area-inset-bottom)] shadow-[var(--shadow-overlay)] outline-none"
      >
        <div
          aria-hidden
          className="flex h-6 shrink-0 cursor-grab touch-none items-center justify-center"
          {...drag.handlers}
        >
          <span className="h-1 w-10 rounded-full bg-line-strong" />
        </div>
        <div className="flex shrink-0 items-center justify-between gap-2 border-b border-line px-4 pb-2">
          <h2 id={titleId} className="font-sans text-base font-semibold tracking-normal">
            {title}
          </h2>
          <button
            type="button"
            aria-label={en.app.close}
            onClick={onClose}
            className="inline-flex size-10 items-center justify-center rounded-sm text-ink-2 hover:bg-raised"
          >
            <Icon name="x" />
          </button>
        </div>
        <div className="min-h-0 flex-1 overflow-y-auto overscroll-contain px-4 py-3">{children}</div>
        {footer && <div className="shrink-0 border-t border-line px-4 py-3">{footer}</div>}
      </div>
    </>
  );
}
