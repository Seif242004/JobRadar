import { useMemo, useState } from 'react';
import { Button, IconButton } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Page, Panel } from '@/components/ui/Page';
import { SkeletonList } from '@/components/ui/Skeleton';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { byDay } from './byDay';
import { NotificationItem } from './NotificationItem';
import { useMarkRead } from './useMarkRead';
import { useNotifications } from './useNotifications';

const t = en.notifications;

export function NotificationsPage() {
  const notifications = useNotifications();
  const markRead = useMarkRead();
  const [onlyUnread, setOnlyUnread] = useState(false);
  const all = useMemo(() => notifications.data?.pages.flatMap((p) => p.items) ?? [], [notifications.data]);
  const items = onlyUnread ? all.filter((n) => !n.readAt) : all;
  const unread = notifications.data?.pages[0]?.unreadCount ?? 0;
  return (
    <Page
      title={t.title}
      actions={
        unread > 0 ? (
          <Button size="sm" icon="check" onClick={() => markRead.mutate('all')}>
            {t.markAllRead}
          </Button>
        ) : undefined
      }
    >
      {notifications.isPending ? (
        <SkeletonList />
      ) : notifications.isError && !notifications.data ? (
        <ErrorState error={notifications.error} onRetry={() => void notifications.refetch()} />
      ) : all.length === 0 ? (
        <EmptyState icon="bell" body={t.empty} />
      ) : (
        <>
          {(onlyUnread || (unread > 0 && unread < all.length)) && (
            <label className="inline-flex min-h-11 cursor-pointer items-center gap-2 self-start text-sm text-ink-2">
              <input
                type="checkbox"
                checked={onlyUnread}
                onChange={(e) => setOnlyUnread(e.target.checked)}
                className="size-4 accent-[var(--accent)]"
              />
              {t.onlyUnread}
            </label>
          )}
          {items.length === 0 && <EmptyState icon="bell" body={t.noneUnread} />}
          {byDay(items).map((group) => (
            <section key={group.day} aria-labelledby={`day-${group.day}`} className="flex flex-col gap-2">
              <h2
                id={`day-${group.day}`}
                className="font-sans text-sm font-semibold tracking-normal text-ink-2"
              >
                {t.days[group.day]}
              </h2>
              <Panel as="div">
                <ul className="divide-y divide-line">
                  {group.items.map((n) => (
                    <li key={n.id} className="flex items-start">
                      <div className="min-w-0 flex-1">
                        <NotificationItem n={n} onOpen={() => !n.readAt && markRead.mutate(n.id)} />
                      </div>
                      {!n.readAt && (
                        <IconButton
                          icon="check"
                          label={fmt(t.markOneRead, { title: n.title })}
                          className="mt-1 mr-1 shrink-0"
                          onClick={() => markRead.mutate(n.id)}
                        />
                      )}
                    </li>
                  ))}
                </ul>
              </Panel>
            </section>
          ))}
          {notifications.hasNextPage && (
            <div className="text-center">
              <Button
                size="sm"
                variant="ghost"
                loading={notifications.isFetchingNextPage}
                onClick={() => void notifications.fetchNextPage()}
              >
                {en.app.loadMore}
              </Button>
            </div>
          )}
        </>
      )}
    </Page>
  );
}
