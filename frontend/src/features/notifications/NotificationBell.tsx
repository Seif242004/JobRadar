import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import { Button, ButtonLink } from '@/components/ui/Button';
import { Dialog } from '@/components/ui/Dialog';
import { ErrorState } from '@/components/ui/ErrorState';
import { Icon } from '@/components/ui/Icon';
import { Skeleton } from '@/components/ui/Skeleton';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { setBadge } from '@/lib/appBadge';
import { useMediaQuery } from '@/lib/useMediaQuery';
import { NotificationItem } from './NotificationItem';
import { useMarkRead } from './useMarkRead';
import { useNotifications } from './useNotifications';

const t = en.notifications;

/**
 * Bell with the unread count. It opens a small popover of the latest notifications, or on a phone the same
 * window everything else opens in.
 */
export function NotificationBell() {
  const notifications = useNotifications();
  const markRead = useMarkRead();
  const [open, setOpen] = useState(false);
  const phone = useMediaQuery('(width < 48rem)');
  const wrapper = useRef<HTMLDivElement>(null);
  const panel = useRef<HTMLDivElement>(null);
  const button = useRef<HTMLButtonElement>(null);
  const first = notifications.data?.pages[0];
  const unread = first?.unreadCount ?? 0;
  const known = first !== undefined;
  useEffect(() => {
    if (known) setBadge(unread);
  }, [known, unread]);
  useEffect(() => {
    if (!open || phone) return;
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
    return () => {
      document.removeEventListener('pointerdown', onDown);
      document.removeEventListener('keydown', onKey);
    };
  }, [open, phone]);

  const close = () => {
    setOpen(false);
  };
  const markAll = unread > 0 && (
    <Button size="sm" variant="ghost" onClick={() => markRead.mutate('all')}>
      {t.markAllRead}
    </Button>
  );
  const list = first?.items.length ? (
    <ul className="divide-y divide-line">
      {first.items.slice(0, 6).map((n) => (
        <li key={n.id}>
          <NotificationItem
            compact
            n={n}
            onOpen={() => {
              if (!n.readAt) markRead.mutate(n.id);
              close();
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
      {phone ? (
        <Dialog
          open={open}
          onClose={close}
          title={t.title}
          footer={
            <>
              {markAll}
              <ButtonLink to="/notifications" size="sm" onClick={close}>
                {t.seeAll}
              </ButtonLink>
            </>
          }
        >
          <div className="-mx-5 -my-4">{list}</div>
        </Dialog>
      ) : (
        open && (
          <div
            ref={panel}
            id="notification-popover"
            role="dialog"
            aria-label={t.title}
            tabIndex={-1}
            className="pop-origin absolute right-0 z-50 mt-2 flex max-h-[min(70vh,32rem)] w-[22rem] flex-col rounded-lg border border-line-strong bg-surface shadow-[var(--shadow-overlay)] outline-none"
          >
            <div className="flex shrink-0 items-center justify-between gap-2 border-b border-line px-4 py-2.5">
              <h2 className="font-sans text-sm font-semibold tracking-normal">{t.title}</h2>
              {markAll}
            </div>
            <div className="min-h-0 flex-1 overflow-y-auto overscroll-contain">{list}</div>
            <div className="shrink-0 border-t border-line p-2">
              <Link
                to="/notifications"
                onClick={close}
                className="block rounded-sm px-2 py-1.5 text-center text-sm font-medium text-accent-strong hover:bg-raised"
              >
                {t.seeAll}
              </Link>
            </div>
          </div>
        )
      )}
    </div>
  );
}
