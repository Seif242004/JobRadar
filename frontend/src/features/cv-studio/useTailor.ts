import { useMutation, useQueryClient } from '@tanstack/react-query';
import { qk } from '@/api/queryKeys';
import { tailoringApi, type CvVersion } from '@/api/tailoring';
import { useToast } from '@/components/ui/toastContext';
import { useProfile } from '@/features/matches/useProfile';
import { useResume } from '@/features/resume/storage';
import { useSaveToBank } from '@/features/resume/useSaveToBank';
import { en } from '@/i18n/en';
import { cv as cvText } from '@/i18n/cv';
import { messageOf } from '@/lib/http/errors';

const t = cvText;

/**
 * Tailors a CV for a posting and opens it when it is ready. Tailoring picks from the bullet bank, so
 * lines of the CV the bank lacks, and an education the profile lacks, are copied there first. 202 PENDING is polled until READY or FAILED.
 */
export function useTailor(onReady: (cv: CvVersion) => void) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [resume] = useResume();
  const profile = useProfile();
  const bank = useSaveToBank(resume, profile.data, { quiet: true });
  const copyFirst = bank.incomplete && !bank.blocked;
  return useMutation({
    mutationFn: async (postingId: string) => {
      if (copyFirst) await bank.save.mutateAsync();
      return tailoringApi.tailorAndWait(postingId);
    },
    onSuccess: (cv) => {
      void queryClient.invalidateQueries({ queryKey: qk.cv.all });
      if (cv.status === 'READY') onReady(cv);
      else if (cv.status === 'FAILED') toast.show(cv.error ?? t.failed, 'error');
      else toast.show(en.posting.tailorStillRunning, 'info');
    },
    onError: (error) => toast.show(messageOf(error), 'error'),
  });
}
