import { useMutation, useQueryClient } from '@tanstack/react-query';
import { profileApi, type Profile } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { useToast } from '@/components/ui/toastContext';
import { resume as resumeText } from '@/i18n/resume';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';
import type { Resume } from './model';
import { hasTemplateText, headerFromResume, newBullets } from './toProfile';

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
  // Accounts set up before this was kept have a CV with an education and a profile without one.
  const education = resume ? (headerFromResume(resume).education ?? []) : [];
  const lacksEducation = Boolean(profile) && education.length > 0 && !profile?.header.education.length;
  const save = useMutation({
    mutationFn: async () => {
      const added = pending.length > 0 ? await profileApi.addBullets(pending) : 0;
      // A CV made on the server takes the education from the profile, which nothing else fills in.
      if (profile && lacksEducation)
        await profileApi.saveHeader({ ...profile.header, education }).catch(() => undefined);
      return added;
    },
    onSuccess: (n) => {
      void queryClient.invalidateQueries({ queryKey: qk.profile, exact: true });
      if (!quiet) toast.show(fmt(resumeText.bank.saved, { n }), 'success');
    },
    onError: (e) => {
      void queryClient.invalidateQueries({ queryKey: qk.profile, exact: true });
      toast.show(messageOf(e), 'error');
    },
  });
  return { pending: pending.length, blocked, save, incomplete: pending.length > 0 || lacksEducation };
}
