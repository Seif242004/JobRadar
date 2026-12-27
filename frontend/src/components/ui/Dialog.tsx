import { useEffect, useId, useRef, type ReactNode } from 'react';
import { en } from '@/i18n/en';
import { cn } from '@/lib/cn';
import { IconButton } from './Button';

interface DialogProps {
  open: boolean;
  onClose: () => void;
  title: string;
  children: ReactNode;
  footer?: ReactNode;
  /** Room for a document (a CV page) instead of a short message. */
  wide?: boolean;
}

/**
 * Modal built on the native <dialog>: showModal() gives the focus trap, Escape, inert background
 * and top layer for free. Focus returns to the opener when it closes.
 */
export function Dialog({ open, onClose, title, children, footer, wide = false }: DialogProps) {
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const opener = useRef<Element | null>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) {
      opener.current = document.activeElement;
      // jsdom lacks showModal; fall back to the open attribute there.
      if (typeof dialog.showModal === 'function') dialog.showModal();
      else dialog.setAttribute('open', '');
    } else if (!open && dialog.open) {
      if (typeof dialog.close === 'function') dialog.close();
      else dialog.removeAttribute('open');
      if (opener.current instanceof HTMLElement) opener.current.focus();
    }
  }, [open]);

  // The page behind stays where it was: a swipe inside a short dialog used to scroll it away.
  useEffect(() => {
    if (!open) return;
    const before = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    return () => {
      document.body.style.overflow = before;
    };
  }, [open]);

  return (
    <dialog
      ref={ref}
      aria-labelledby={titleId}
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      onClick={(e) => {
        if (e.target === ref.current) onClose();
      }}
      className={cn(
        'm-auto max-h-[calc(100dvh-1.5rem)] overflow-hidden rounded-lg border border-line-strong bg-surface p-0 text-ink shadow-[var(--shadow-overlay)]',
        wide ? 'w-[min(96vw,46rem)]' : 'w-[min(92vw,32rem)]',
      )}
    >
      {open && (
        // The title and the buttons stay put; only what is between them scrolls.
        <div className="flex max-h-[calc(100dvh-1.625rem)] flex-col">
          <div className="flex shrink-0 items-start justify-between gap-4 px-5 pt-5 pb-3">
            <h2 id={titleId} className="text-xl font-semibold">
              {title}
            </h2>
            <IconButton icon="x" label={en.app.close} size="sm" onClick={onClose} />
          </div>
          <div
            className={cn(
              'min-h-0 flex-1 overflow-y-auto overscroll-contain px-5 pt-1 text-ink-2',
              footer ? 'pb-4' : 'pb-5',
            )}
          >
            {children}
          </div>
          {footer && (
            <div className="flex shrink-0 flex-wrap justify-end gap-2 border-t border-line px-5 py-3">
              {footer}
            </div>
          )}
        </div>
      )}
    </dialog>
  );
}
