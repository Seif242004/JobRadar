import { useMutation, useQueryClient } from '@tanstack/react-query';
import { profileApi, type Profile } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { useToast } from '@/components/ui/toastContext';
import { useProfile } from '@/features/matches/useProfile';
import { ai } from '@/i18n/ai';
import { messageOf } from '@/lib/http/errors';

/** Whether the person agreed that the AI may read their CV; `known` is false while a server is too old to ask. */
export function useAiConsent() {
  const profile = useProfile();
  const queryClient = useQueryClient();
  const toast = useToast();
  const consent = profile.data?.preferences.aiConsent;
  const save = useMutation({
    mutationFn: (on: boolean) => profileApi.saveAiConsent(on),
    onSuccess: (preferences, on) => {
      queryClient.setQueryData<Profile>(qk.profile, (old) => (old ? { ...old, preferences } : old));
      toast.show(on ? ai.saved.on : ai.saved.off, 'success');
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  return {
    known: consent !== undefined,
    // Shows the answer at once; a failed save puts it back.
    on: save.isPending ? save.variables : consent === true,
    busy: save.isPending,
    set: save.mutate,
  };
}
