import { useMutation, useQueryClient } from '@tanstack/react-query';
import { profileApi, type Profile } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { useToast } from '@/components/ui/toastContext';
import { resume as resumeText } from '@/i18n/resume';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';
import type { Resume } from './model';
import { hasTemplateText, newBullets } from './toProfile';

/**
 * Copies the CV's lines into the bullet bank, so matching and tailoring can use them. Lines the bank
 * already has are skipped, and nothing is copied while the template's sample text is still there.
 */
export function useSaveToBank(
  resume: Resume | null,
  profile: Profile | undefined,
  /** Setting up says it on the page, and a message would lie over the next step's fields. */
  { quiet = false }: { quiet?: boolean } = {},
) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const pending = resume ? newBullets(resume, profile) : [];
  const blocked = resume ? hasTemplateText(resume) : true;
  const save = useMutation({
    mutationFn: () => profileApi.addBullets(pending),
    onSuccess: (n) => {
      void queryClient.invalidateQueries({ queryKey: qk.profile, exact: true });
      if (!quiet) toast.show(fmt(resumeText.bank.saved, { n }), 'success');
    },
    onError: (e) => {
      void queryClient.invalidateQueries({ queryKey: qk.profile, exact: true });
      toast.show(messageOf(e), 'error');
    },
  });
  return { pending: pending.length, blocked, save };
}
