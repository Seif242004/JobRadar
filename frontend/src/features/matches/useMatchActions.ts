import { useQueryClient } from '@tanstack/react-query';
import { useCallback } from 'react';
import { matchingApi, type MatchSummary } from '@/api/matching';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { buzz } from '@/lib/haptics';
import { messageOf } from '@/lib/http/errors';
import { countMark, markMatch, refreshSoon, settled, takeOut } from './matchCache';

const t = en.matches;

/**
 * Save and hide straight from a list card, the quick actions every phone job app puts on its cards.
 * Both show at once everywhere the job is listed, the radar included, and are sent right away: closing
 * the app a second later must not bring a hidden job back. Hiding offers an Undo.
 */
export function useMatchActions() {
  const queryClient = useQueryClient();
  const toast = useToast();

  const toggleSave = useCallback(
    (match: MatchSummary) => {
      const saving = match.feedback !== 'SAVED';
      const before = match.feedback ?? null;
      const mark = (feedback: MatchSummary['feedback']) => {
        markMatch(queryClient, match.postingId, feedback);
      };
      buzz(saving ? 12 : 6);
      mark(saving ? 'SAVED' : null);
      const call = saving
        ? matchingApi.feedback(match.postingId, 'SAVED')
        : matchingApi.clearFeedback(match.postingId);
      call
        .then(() => {
          toast.show(saving ? t.savedToast : t.unsavedToast, 'success', { durationMs: 2500 });
          settled(queryClient, match.postingId);
        })
        .catch((error: unknown) => {
          mark(before);
          toast.show(messageOf(error), 'error');
        });
    },
    [queryClient, toast],
  );

  const hide = useCallback(
    (match: Pick<MatchSummary, 'postingId' | 'feedback'>, kind: 'HIDDEN' | 'SKIPPED' = 'HIDDEN') => {
      buzz(10);
      const same = (m: MatchSummary) => m.postingId === match.postingId;
      const mark = (feedback: MatchSummary['feedback']) => {
        markMatch(queryClient, match.postingId, feedback);
      };
      // A skipped job stays under All, so it is only marked; a hidden one goes from everywhere.
      if (kind === 'SKIPPED') mark(kind);
      const before = match.feedback ?? null;
      const back = kind === 'HIDDEN' ? takeOut(queryClient, same) : null;
      if (back) countMark(queryClient, before, kind);
      const putBack = back
        ? () => {
            back();
            countMark(queryClient, kind, before);
          }
        : () => {
            mark(before);
          };
      const sent = matchingApi.feedback(match.postingId, kind);
      sent
        .then(() => {
          settled(queryClient, match.postingId);
        })
        .catch((error: unknown) => {
          putBack();
          refreshSoon(queryClient);
          toast.show(messageOf(error), 'error');
        });
      toast.show(kind === 'HIDDEN' ? en.posting.hiddenToast : en.posting.skippedToast, 'info', {
        durationMs: 7000,
        action: {
          label: en.app.undo,
          onClick: () => {
            putBack();
            sent
              .then(() =>
                match.feedback === 'SAVED'
                  ? matchingApi.feedback(match.postingId, 'SAVED')
                  : matchingApi.clearFeedback(match.postingId),
              )
              .then(() => {
                settled(queryClient, match.postingId);
              })
              .catch((error: unknown) => {
                refreshSoon(queryClient);
                toast.show(messageOf(error), 'error');
              });
          },
        },
      });
    },
    [queryClient, toast],
  );

  const putBack = useCallback(
    (match: MatchSummary) => {
      const before = match.feedback ?? null;
      markMatch(queryClient, match.postingId, null);
      matchingApi
        .clearFeedback(match.postingId)
        .then(() => {
          toast.show(t.putBackToast, 'success', { durationMs: 2500 });
          settled(queryClient, match.postingId);
          // Nothing here holds a hidden job, so the lists it returns to have to be asked for again.
          if (before === 'HIDDEN') refreshSoon(queryClient, 300);
        })
        .catch((error: unknown) => {
          markMatch(queryClient, match.postingId, before);
          toast.show(messageOf(error), 'error');
        });
    },
    [queryClient, toast],
  );

  return { toggleSave, hide, putBack };
}
