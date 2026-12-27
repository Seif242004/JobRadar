import { useInfiniteQuery, type InfiniteData } from '@tanstack/react-query';
import { notificationsApi, notificationsPage, type Notification } from '@/api/notifications';
import { fromOpening } from '@/api/opening';
import { qk } from '@/api/queryKeys';

export type NotificationPage = Awaited<ReturnType<typeof notificationsApi.list>>;
export type NotificationsData = InfiniteData<NotificationPage, string | null>;

export const useNotifications = () =>
  useInfiniteQuery({
    queryKey: qk.notifications.list,
    queryFn: ({ pageParam, signal }) => {
      const ask = () => notificationsApi.list(pageParam, signal);
      return pageParam === null ? fromOpening('notifications', notificationsPage, ask) : ask();
    },
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.nextCursor ?? undefined,
  });

/** Pure cache updates, shared by the live stream and the mark-read mutations. */
export function prependNotification(
  data: NotificationsData | undefined,
  n: Notification,
): NotificationsData | undefined {
  if (!data) return data;
  const [first, ...rest] = data.pages;
  if (!first || first.items.some((x) => x.id === n.id)) return data;
  return {
    ...data,
    pages: [
      { ...first, items: [n, ...first.items], unreadCount: first.unreadCount + (n.readAt ? 0 : 1) },
      ...rest,
    ],
  };
}

export function markReadInCache(
  data: NotificationsData | undefined,
  id: string,
): NotificationsData | undefined {
  if (!data) return data;
  const now = new Date().toISOString();
  let cleared = 0;
  const pages = data.pages.map((p) => ({
    ...p,
    items: p.items.map((n) => {
      if (n.readAt || (id !== 'all' && n.id !== id)) return n;
      cleared++;
      return { ...n, readAt: now };
    }),
  }));
  const [first, ...rest] = pages;
  if (!first) return data;
  return {
    ...data,
    pages: [{ ...first, unreadCount: id === 'all' ? 0 : Math.max(0, first.unreadCount - cleared) }, ...rest],
  };
}

/** Where a notification leads: its deep link if it is in-app, else the posting. */
export function hrefOf(n: Notification): string | null {
  if (n.deepLink?.startsWith('/')) return n.deepLink;
  if (n.postingId) return `/postings/${n.postingId}`;
  return null;
}
