import { useMemo } from 'react';
import { Button } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Page, Panel } from '@/components/ui/Page';
import { SkeletonList } from '@/components/ui/Skeleton';
import { en } from '@/i18n/en';
import { NotificationItem } from './NotificationItem';
import { useMarkRead } from './useMarkRead';
import { useNotifications } from './useNotifications';

const t = en.notifications;

export function NotificationsPage() {
  const notifications = useNotifications();
  const markRead = useMarkRead();
  const items = useMemo(() => notifications.data?.pages.flatMap((p) => p.items) ?? [], [notifications.data]);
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
      ) : items.length === 0 ? (
        <EmptyState icon="bell" body={t.empty} />
      ) : (
        <Panel as="div">
          <ul className="divide-y divide-line">
            {items.map((n) => (
              <li key={n.id} className="flex items-center">
                <div className="min-w-0 flex-1">
                  <NotificationItem n={n} onOpen={() => !n.readAt && markRead.mutate(n.id)} />
                </div>
                {!n.readAt && (
                  <Button size="sm" variant="ghost" className="mr-3" onClick={() => markRead.mutate(n.id)}>
                    {t.markRead}
                  </Button>
                )}
              </li>
            ))}
          </ul>
          {notifications.hasNextPage && (
            <div className="border-t border-line p-3 text-center">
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
        </Panel>
      )}
    </Page>
  );
}
