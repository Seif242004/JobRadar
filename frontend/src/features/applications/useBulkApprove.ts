import { useQueryClient } from '@tanstack/react-query';
import { useCallback, useState } from 'react';
import { applicationsApi, type Application } from '@/api/applications';
import type { CursorPage } from '@/api/common';
import { qk } from '@/api/queryKeys';
import { ApiError, messageOf } from '@/lib/http/errors';

export interface BulkResult {
  approved: string[];
  failed: { id: string; reason: string }[];
}

/**
 * Approves applications one at a time. Sequential on purpose: the service enforces the daily cap
 * per approval, and a 409 daily-cap-reached means every remaining approval would fail too, so
 * the loop stops there instead of firing doomed requests.
 */
export function useBulkApprove() {
  const queryClient = useQueryClient();
  const [progress, setProgress] = useState<{ done: number; total: number } | null>(null);

  const run = useCallback(
    async (ids: string[]): Promise<BulkResult> => {
      const result: BulkResult = { approved: [], failed: [] };
      setProgress({ done: 0, total: ids.length });
      for (const [i, id] of ids.entries()) {
        try {
          await applicationsApi.approve(id);
          result.approved.push(id);
          // Take it out of the queue right away so the list reflects progress.
          queryClient.setQueryData<CursorPage<Application>>(qk.applications.list('PROPOSED'), (old) =>
            old ? { ...old, items: old.items.filter((a) => a.id !== id) } : old,
          );
        } catch (error) {
          result.failed.push({ id, reason: messageOf(error) });
          if (error instanceof ApiError && error.code === 'daily-cap-reached') {
            for (const rest of ids.slice(i + 1)) result.failed.push({ id: rest, reason: messageOf(error) });
            break;
          }
        }
        setProgress({ done: i + 1, total: ids.length });
      }
      setProgress(null);
      await queryClient.invalidateQueries({ queryKey: qk.applications.all });
      return result;
    },
    [queryClient],
  );

  return { run, progress };
}
