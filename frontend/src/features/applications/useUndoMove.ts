import { useQueryClient } from '@tanstack/react-query';
import { useCallback } from 'react';
import { applicationsApi, type Application } from '@/api/applications';
import { qk } from '@/api/queryKeys';
import { useToast, type ToastAction } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';

const t = en.applications;

/** Takes back the last change of stage: Rejected, Offer and Withdrawn had no way back before. */
export function useUndoMove() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const undo = useCallback(
    (id: string) => {
      applicationsApi
        .undo(id)
        .then((app) => {
          toast.show(fmt(t.movedBack, { status: t.statuses[app.status] }), 'success');
        })
        .catch((error: unknown) => {
          toast.show(messageOf(error), 'error');
        })
        .finally(() => void queryClient.invalidateQueries({ queryKey: qk.applications.all }));
    },
    [queryClient, toast],
  );
  /** The button for the "Moved to" toast; none on a server that cannot take a change back. */
  const action = useCallback(
    (app: Application): { action?: ToastAction; durationMs?: number } =>
      app.notes === undefined || app.status === 'SENT'
        ? {}
        : { durationMs: 7000, action: { label: en.app.undo, onClick: () => undo(app.id) } },
    [undo],
  );
  return { undo, action };
}
