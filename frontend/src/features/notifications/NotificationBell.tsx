import { useEffect, useRef, useState, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { Link } from 'react-router';
import { Button } from '@/components/ui/Button';
import { ErrorState } from '@/components/ui/ErrorState';
import { Icon } from '@/components/ui/Icon';
import { Skeleton } from '@/components/ui/Skeleton';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { setBadge } from '@/lib/appBadge';
import { cn } from '@/lib/cn';
import { useSheetDrag } from '@/lib/motion';
import { useMediaQuery } from '@/lib/useMediaQuery';
import { NotificationItem } from './NotificationItem';
import { useMarkRead } from './useMarkRead';
import { useNotifications } from './useNotifications';

const t = en.notifications;

/**
 * Bell with the unread count. It opens a small popover of the latest notifications, or on a phone
 * a sheet from the bottom of the screen that fits between the safe areas and scrolls inside.
 */
export function NotificationBell() {
  const notifications = useNotifications();
  const markRead = useMarkRead();
  const [open, setOpen] = useState(false);
  const phone = !useMediaQuery('(min-width: 40rem)');
  const wrapper = useRef<HTMLDivElement>(null);
  const panel = useRef<HTMLDivElement>(null);
  const button = useRef<HTMLButtonElement>(null);
  const first = notifications.data?.pages[0];
  const unread = first?.unreadCount ?? 0;
  const known = first !== undefined;
  useEffect(() => {
    if (known) setBadge(unread);
  }, [known, unread]);
  const drag = useSheetDrag(() => {
    setOpen(false);
  });

  useEffect(() => {
    if (!open) return;
    const onDown = (e: PointerEvent) => {
      const target = e.target as Node;
      if (!wrapper.current?.contains(target) && !panel.current?.contains(target)) setOpen(false);
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setOpen(false);
        button.current?.focus();
      }
    };
    document.addEventListener('pointerdown', onDown);
    document.addEventListener('keydown', onKey);
    panel.current?.focus();
    // The sheet covers the page on a phone, so the page behind it should not scroll.
    const overflow = document.body.style.overflow;
    if (phone) document.body.style.overflow = 'hidden';
    return () => {
      document.removeEventListener('pointerdown', onDown);
      document.removeEventListener('keydown', onKey);
      document.body.style.overflow = overflow;
    };
  }, [open, phone]);

  // On a phone the sheet is drawn at the end of the page, above the bottom bar and the header.
  const sheet = (): ReactNode => (
    <>
      {phone && (
        <div
          aria-hidden
          className="fixed inset-0 z-40 bg-black/40"
          onClick={() => {
            setOpen(false);
          }}
        />
      )}
      <div
        ref={panel}
        id="notification-popover"
        role="dialog"
        aria-label={t.title}
        tabIndex={-1}
        style={phone ? drag.style : undefined}
        className={cn(
          'z-50 flex flex-col border border-line-strong bg-surface shadow-[var(--shadow-overlay)] outline-none',
          phone
            ? 'sheet-in fixed inset-x-0 bottom-0 max-h-[min(70dvh,32rem)] rounded-t-xl border-b-0 pb-[env(safe-area-inset-bottom)]'
            : 'pop-origin absolute right-0 mt-2 max-h-[min(70vh,32rem)] w-[22rem] rounded-lg',
        )}
      >
        {/* The handle drags the sheet: down past 80px closes it, up past the top rubber-bands. */}
        {phone && (
          <div
            aria-hidden
            className="flex h-6 shrink-0 touch-none cursor-grab items-center justify-center"
            {...drag.handlers}
          >
            <span className="h-1 w-10 rounded-full bg-line-strong" />
          </div>
        )}
        <div className="flex shrink-0 items-center justify-between gap-2 border-b border-line px-4 py-2.5">
          <h2 className="font-sans text-sm font-semibold tracking-normal">{t.title}</h2>
          <div className="flex items-center gap-1">
            {unread > 0 && (
              <Button size="sm" variant="ghost" onClick={() => markRead.mutate('all')}>
                {t.markAllRead}
              </Button>
            )}
            {phone && (
              <button
                type="button"
                aria-label={en.app.close}
                onClick={() => {
                  setOpen(false);
                }}
                className="inline-flex size-10 items-center justify-center rounded-sm text-ink-2 hover:bg-raised"
              >
                <Icon name="x" />
              </button>
            )}
          </div>
        </div>
        {first?.items.length ? (
          <ul className="min-h-0 flex-1 divide-y divide-line overflow-y-auto overscroll-contain">
            {first.items.slice(0, 6).map((n) => (
              <li key={n.id}>
                <NotificationItem
                  compact
                  n={n}
                  onOpen={() => {
                    if (!n.readAt) markRead.mutate(n.id);
                    setOpen(false);
                  }}
                />
              </li>
            ))}
          </ul>
        ) : notifications.isPending ? (
          <div className="flex flex-col gap-3 p-4">
            <Skeleton className="h-10" />
            <Skeleton className="h-10" />
            <Skeleton className="h-10" />
          </div>
        ) : !first ? (
          <div className="p-4">
            <ErrorState error={notifications.error} onRetry={() => void notifications.refetch()} />
          </div>
        ) : (
          <p className="px-4 py-6 text-sm text-ink-2">{t.empty}</p>
        )}
        <div className="shrink-0 border-t border-line p-2">
          <Link
            to="/notifications"
            onClick={() => {
              setOpen(false);
            }}
            className="block rounded-sm px-2 py-1.5 text-center text-sm font-medium text-accent-strong hover:bg-raised"
          >
            {t.seeAll}
          </Link>
        </div>
      </div>
    </>
  );

  return (
    <div ref={wrapper} className="relative">
      <button
        ref={button}
        type="button"
        aria-label={unread > 0 ? fmt(t.bell, { n: unread }) : t.bellNone}
        title={t.title}
        aria-expanded={open}
        aria-controls="notification-popover"
        onClick={() => {
          setOpen((o) => !o);
        }}
        className="relative inline-flex size-10 items-center justify-center rounded-sm text-ink-2 hover:bg-raised hover:text-ink"
      >
        <Icon name="bell" />
        {unread > 0 && (
          <span
            aria-hidden
            className="absolute top-1 right-1 grid h-[1.125rem] min-w-[1.125rem] place-items-center rounded-full bg-hot px-1 text-[11px] font-semibold text-canvas figure"
          >
            <span className="glyph-center">{unread > 9 ? '9+' : unread}</span>
          </span>
        )}
      </button>
      {open && (phone ? createPortal(<>{sheet()}</>, document.body) : sheet())}
    </div>
  );
}
