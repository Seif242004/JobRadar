import { useQueryClient, type InfiniteData } from '@tanstack/react-query';
import { useCallback } from 'react';
import { matchingApi, type MatchSummary } from '@/api/matching';
import { qk } from '@/api/queryKeys';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { buzz } from '@/lib/haptics';
import { messageOf } from '@/lib/http/errors';
import { useUndoable } from '@/lib/useUndoable';

interface Page {
  items: MatchSummary[];
  nextCursor?: string | null | undefined;
}
type Lists = InfiniteData<Page, string | null>;

const t = en.matches;

/**
 * Save and hide straight from a list card, the quick actions every phone job app puts on its cards.
 * Both show at once: saving flips the bookmark, hiding takes the card out with an Undo toast and
 * only tells the server once the undo window has passed.
 */
export function useMatchActions() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const undoable = useUndoable();
  const listKey = [...qk.matches.all, 'list'];

  /** Every cached match list, edited in place, so all tabs agree without waiting for a refetch. */
  const editLists = useCallback(
    (edit: (items: MatchSummary[]) => MatchSummary[]) => {
      queryClient.setQueriesData<Lists>({ queryKey: listKey }, (data) =>
        data ? { ...data, pages: data.pages.map((p) => ({ ...p, items: edit(p.items) })) } : data,
      );
    },
    // listKey is rebuilt each render but always the same two strings.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [queryClient],
  );

  const refresh = useCallback(() => {
    void queryClient.invalidateQueries({ queryKey: qk.matches.all });
  }, [queryClient]);

  const toggleSave = useCallback(
    (match: MatchSummary) => {
      const saving = match.feedback !== 'SAVED';
      const before = match.feedback ?? null;
      buzz(saving ? 12 : 6);
      editLists((items) =>
        items.map((m) => (m.postingId === match.postingId ? { ...m, feedback: saving ? 'SAVED' : null } : m)),
      );
      const call = saving
        ? matchingApi.feedback(match.postingId, 'SAVED')
        : matchingApi.clearFeedback(match.postingId);
      call
        .then(() => {
          toast.show(saving ? t.savedToast : t.unsavedToast, 'success', { durationMs: 2500 });
          refresh();
        })
        .catch((error: unknown) => {
          editLists((items) =>
            items.map((m) => (m.postingId === match.postingId ? { ...m, feedback: before } : m)),
          );
          toast.show(messageOf(error), 'error');
        });
    },
    [editLists, refresh, toast],
  );

  const hide = useCallback(
    (match: MatchSummary) => {
      // Where the card sat in each list, so Undo puts it back in the same spot.
      const snapshot = queryClient.getQueriesData<Lists>({ queryKey: listKey });
      buzz(10);
      undoable({
        message: en.posting.hiddenToast,
        apply: () => {
          editLists((items) => items.filter((m) => m.postingId !== match.postingId));
        },
        revert: () => {
          for (const [key, data] of snapshot) queryClient.setQueryData(key, data);
        },
        commit: () => {
          matchingApi
            .feedback(match.postingId, 'HIDDEN')
            .then(refresh)
            .catch((error: unknown) => {
              for (const [key, data] of snapshot) queryClient.setQueryData(key, data);
              toast.show(messageOf(error), 'error');
            });
        },
      });
    },
    // listKey: see editLists.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [editLists, queryClient, refresh, toast, undoable],
  );

  return { toggleSave, hide };
}
