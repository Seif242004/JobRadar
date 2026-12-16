import { useMutation, useQueryClient } from '@tanstack/react-query';
import { notificationsApi } from '@/api/notifications';
import { qk } from '@/api/queryKeys';
import { markReadInCache, type NotificationsData } from './useNotifications';

/** Optimistic: the dot disappears immediately; a failure refetches the real state. */
export function useMarkRead() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (id: string) =>
      id === 'all' ? notificationsApi.markAllRead() : notificationsApi.markRead(id),
    onMutate: (id) => {
      queryClient.setQueryData<NotificationsData>(qk.notifications.list, (d) => markReadInCache(d, id));
    },
    onError: () => void queryClient.invalidateQueries({ queryKey: qk.notifications.list }),
  });
}
