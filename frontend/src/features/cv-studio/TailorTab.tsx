import { useMutation, useQueryClient } from '@tanstack/react-query';
import { qk } from '@/api/queryKeys';
import { tailoringApi } from '@/api/tailoring';
import { Button } from '@/components/ui/Button';
import { useToast } from '@/components/ui/toastContext';
import { useProfile } from '@/features/matches/useProfile';
import { AtsTab } from '@/features/resume/AtsTab';
import { useResume } from '@/features/resume/storage';
import { useSaveToBank } from '@/features/resume/useSaveToBank';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';
import { useWorkProgress } from '@/lib/motion';
import { VersionsTab } from './VersionsTab';

const t = en.cv;

/**
 * One place for "does my CV fit this job?": pick a match or paste a job, see the ATS report, and
 * tailor a one-page CV for it. The tailored CVs already made are listed underneath.
 */
export function TailorTab({
  postingId,
  onPick,
  onOpenEditor,
}: {
  postingId: string | null;
  onPick: (postingId: string) => void;
  onOpenEditor: () => void;
}) {
  return (
    <div className="flex flex-col gap-8">
      <AtsTab
        postingId={postingId}
        onOpenEditor={onOpenEditor}
        onPick={onPick}
        pickedActions={(id) => <TailorButton postingId={id} />}
      />
      <section aria-labelledby="cv-tailored-title" className="flex flex-col gap-3">
        <h2 id="cv-tailored-title" className="text-xl font-semibold">
          {t.tabs.versions}
        </h2>
        <VersionsTab />
      </section>
    </div>
  );
}

function TailorButton({ postingId }: { postingId: string }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const p = en.posting;
  const [resume] = useResume();
  const profile = useProfile();
  const bank = useSaveToBank(resume, profile.data);
  const copyFirst = bank.pending > 0 && !bank.blocked;
  const tailor = useMutation({
    // Tailoring picks from the bullet bank, so lines of the CV the bank lacks go there first.
    // 202 PENDING is then polled until the version is READY or FAILED.
    mutationFn: async () => {
      if (copyFirst) await bank.save.mutateAsync();
      return tailoringApi.tailorAndWait(postingId);
    },
    onSuccess: (cv) => {
      void queryClient.invalidateQueries({ queryKey: qk.cv.all });
      if (cv.status === 'READY') toast.show(fmt(p.tailored, { n: Math.round(cv.atsScore ?? 0) }), 'success');
      else if (cv.status === 'FAILED') toast.show(cv.error ?? t.failed, 'error');
      else toast.show(p.tailorStillRunning, 'info');
    },
    onError: (error) => toast.show(messageOf(error), 'error'),
  });
  const progress = useWorkProgress(tailor.isPending);
  return (
    <div className="flex flex-col gap-1">
      <Button
        variant="primary"
        icon="file"
        progress={progress}
        disabled={tailor.isPending}
        onClick={() => tailor.mutate()}
        className="self-start"
      >
        {tailor.isPending ? p.tailoring : t.tailorForJob}
      </Button>
      <p className="text-sm text-ink-3">
        {copyFirst ? fmt(t.tailorForJobCopies, { n: bank.pending }) : t.tailorForJobHint}
      </p>
    </div>
  );
}
