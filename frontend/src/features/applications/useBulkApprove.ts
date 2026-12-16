import { useMutation, useQueryClient } from '@tanstack/react-query';
import { applicationsApi, type Application, type BulkApprove } from '@/api/applications';
import type { CursorPage } from '@/api/common';
import { qk } from '@/api/queryKeys';

/**
 * Approves a selection with one POST /applications/approve. The server answers per id: an email
 * application is sent now (or reports why not), any other channel is approved for the user to
 * apply themselves. Ids that left PROPOSED drop out of the cached queue straight away.
 */
export function useBulkApprove() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (ids: string[]) => applicationsApi.approveMany(ids),
    onSuccess: (result: BulkApprove) => {
      const left = new Set(
        result.results.filter((r) => r.status && r.status !== 'PROPOSED').map((r) => r.id),
      );
      queryClient.setQueryData<CursorPage<Application>>(qk.applications.list('PROPOSED'), (old) =>
        old ? { ...old, items: old.items.filter((a) => !left.has(a.id)) } : old,
      );
    },
    onSettled: () => queryClient.invalidateQueries({ queryKey: qk.applications.all }),
  });
}

/** The last path segment of a problem type, e.g. gmail-not-linked. */
export const problemCode = (type: string | null | undefined) => type?.split('/').pop() ?? null;
