import { useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';
import { notificationSchema, notificationsApi } from '@/api/notifications';
import { qk } from '@/api/queryKeys';
import { useToast } from '@/components/ui/toastContext';
import { ApiError, SessionExpiredError } from '@/lib/http/errors';
import { readSse } from '@/lib/sse';
import { prependNotification, type NotificationsData } from './useNotifications';

const FIRST_AFTER_MS = 2_500;
const FULL_RETRY_MS = 5 * 60_000;
/** A tab nobody looks at gives its place back: the small server holds only so many open streams. */
const HIDDEN_FOR_MS = 60_000;

/**
 * Keeps one SSE connection to /notifications/stream open while the app is mounted. New
 * notifications go straight into the query cache (so the bell and list update without polling);
 * an apply-now alert also shows a toast. Reconnects with capped exponential backoff. A hidden tab closes the
 * stream after a minute and catches up when it is looked at again.
 */
export function useLiveNotifications() {
  const queryClient = useQueryClient();
  const toast = useToast();

  useEffect(() => {
    let abort = new AbortController();
    let attempt = 0;
    let timer: number | undefined;
    let hiding: number | undefined;

    const connect = async () => {
      let full = false;
      const { signal } = abort;
      try {
        const stream = await notificationsApi.stream(signal);
        attempt = 0;
        for await (const event of readSse(stream, signal)) {
          if (event.event !== 'notification') continue;
          let json: unknown;
          try {
            json = JSON.parse(event.data);
          } catch {
            continue;
          }
          const parsed = notificationSchema.safeParse(json);
          if (!parsed.success) continue;
          const n = parsed.data;
          queryClient.setQueryData<NotificationsData>(qk.notifications.list, (d) =>
            prependNotification(d, n),
          );
          if (n.kind === 'APPLY_NOW') toast.show(n.title, 'info');
          if (n.kind === 'APPLY_NOW' || n.kind === 'MATCH')
            void queryClient.invalidateQueries({ queryKey: qk.matches.all });
        }
      } catch (error) {
        if (signal.aborted || error instanceof SessionExpiredError) return;
        full = error instanceof ApiError && error.status === 503;
      }
      if (signal.aborted) return;
      attempt += 1;
      // No room for another live connection: look at what arrived meanwhile, and try again in a while.
      if (full) void queryClient.invalidateQueries({ queryKey: qk.notifications.list });
      const delay = full
        ? FULL_RETRY_MS
        : Math.min(60_000, 1000 * 2 ** Math.min(attempt, 6)) * (0.75 + Math.random() * 0.5);
      timer = window.setTimeout(() => void connect(), delay);
    };

    // Not while the first screen is still waiting for its own answers from a small server.
    timer = window.setTimeout(() => void connect(), FIRST_AFTER_MS);

    const onVisibility = () => {
      window.clearTimeout(hiding);
      if (document.visibilityState === 'hidden') {
        hiding = window.setTimeout(() => {
          window.clearTimeout(timer);
          abort.abort();
        }, HIDDEN_FOR_MS);
      } else if (abort.signal.aborted) {
        abort = new AbortController();
        attempt = 0;
        // What arrived while nobody looked.
        void queryClient.invalidateQueries({ queryKey: qk.notifications.list });
        void connect();
      }
    };
    document.addEventListener('visibilitychange', onVisibility);
    return () => {
      document.removeEventListener('visibilitychange', onVisibility);
      window.clearTimeout(hiding);
      window.clearTimeout(timer);
      abort.abort();
    };
  }, [queryClient, toast]);
}
