import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { NotificationItem } from './NotificationItem';
import { useMarkRead } from './useMarkRead';
import { useNotifications } from './useNotifications';

const t = en.notifications;

/** Bell with the unread count; opens a small popover of the latest notifications. */
export function NotificationBell() {
  const notifications = useNotifications();
  const markRead = useMarkRead();
  const [open, setOpen] = useState(false);
  const wrapper = useRef<HTMLDivElement>(null);
  const button = useRef<HTMLButtonElement>(null);
  const first = notifications.data?.pages[0];
  const unread = first?.unreadCount ?? 0;

  useEffect(() => {
    if (!open) return;
    const onDown = (e: MouseEvent) => {
      if (!wrapper.current?.contains(e.target as Node)) setOpen(false);
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setOpen(false);
        button.current?.focus();
      }
    };
    document.addEventListener('mousedown', onDown);
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('mousedown', onDown);
      document.removeEventListener('keydown', onKey);
    };
  }, [open]);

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
            className="absolute top-1.5 right-1.5 grid min-w-4 place-items-center rounded-full bg-hot px-1 text-[10px] leading-4 font-semibold text-canvas tabular"
          >
            {unread > 9 ? '9+' : unread}
          </span>
        )}
      </button>
      {open && (
        <div
          id="notification-popover"
          role="dialog"
          aria-label={t.title}
          className="absolute right-0 z-40 mt-2 w-[min(92vw,22rem)] rounded-lg border border-line-strong bg-surface shadow-[var(--shadow-overlay)]"
        >
          <div className="flex items-center justify-between border-b border-line px-4 py-2.5">
            <h2 className="font-sans text-sm font-semibold tracking-normal">{t.title}</h2>
            {unread > 0 && (
              <Button size="sm" variant="ghost" onClick={() => markRead.mutate('all')}>
                {t.markAllRead}
              </Button>
            )}
          </div>
          {first?.items.length ? (
            <ul className="max-h-96 divide-y divide-line overflow-y-auto">
              {first.items.slice(0, 6).map((n) => (
                <li key={n.id}>
                  <NotificationItem
                    n={n}
                    onOpen={() => {
                      if (!n.readAt) markRead.mutate(n.id);
                      setOpen(false);
                    }}
                  />
                </li>
              ))}
            </ul>
          ) : (
            <p className="px-4 py-6 text-sm text-ink-2">{t.empty}</p>
          )}
          <div className="border-t border-line p-2">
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
      )}
    </div>
  );
}
