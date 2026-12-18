import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router';
import { matchingApi } from '@/api/matching';
import { qk } from '@/api/queryKeys';
import { tailoringApi, type CvVersion } from '@/api/tailoring';
import { TailoredCvDialog } from '@/components/domain/TailoredCvDialog';
import { Button } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { SkeletonList } from '@/components/ui/Skeleton';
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
const SHOWN = 6;

/**
 * Fitting the CV to jobs, in the order people do it: tailor for one of your matches (one tap each),
 * look at the CVs already made, and check the CV against any job you paste.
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
  const [viewing, setViewing] = useState<CvVersion | null>(null);
  return (
    <div className="flex flex-col gap-10">
      <ForJobs onView={setViewing} />
      <section aria-labelledby="cv-tailored-title" className="flex flex-col gap-3">
        <h2 id="cv-tailored-title" className="text-xl font-semibold">
          {t.tabs.versions}
        </h2>
        <VersionsTab onView={setViewing} />
      </section>
      <section aria-labelledby="cv-check-title" className="flex flex-col gap-3">
        <h2 id="cv-check-title" className="text-xl font-semibold">
          {t.checkAny}
        </h2>
        <AtsTab postingId={postingId} onOpenEditor={onOpenEditor} onPick={onPick} />
      </section>
      <TailoredCvDialog
        cv={viewing}
        onClose={() => {
          setViewing(null);
        }}
      />
    </div>
  );
}

/** The person's best matches, each with its own Tailor CV button and, once made, its CV. */
function ForJobs({ onView }: { onView: (cv: CvVersion) => void }) {
  const [all, setAll] = useState(false);
  const matches = useQuery({
    queryKey: qk.matches.list({ limit: 30 }),
    queryFn: ({ signal }) => matchingApi.list({ limit: 30 }, null, signal),
  });
  const versions = useQuery({
    queryKey: qk.cv.list(),
    queryFn: ({ signal }) => tailoringApi.list({}, signal),
  });
  // Newest first from the service, so the first one seen per job is its latest CV.
  const latest = new Map<string, CvVersion>();
  for (const v of versions.data?.items ?? []) if (!latest.has(v.postingId)) latest.set(v.postingId, v);

  const items = matches.data?.items ?? [];
  const shown = all ? items : items.slice(0, SHOWN);
  return (
    <section aria-labelledby="cv-for-job-title" className="flex flex-col gap-3">
      <div className="flex flex-col gap-1">
        <h2 id="cv-for-job-title" className="text-xl font-semibold">
          {t.forJob.title}
        </h2>
        <p className="text-ink-2">{t.forJob.lede}</p>
      </div>
      {matches.isPending ? (
        <SkeletonList rows={3} />
      ) : items.length === 0 ? (
        <EmptyState icon="list" body={t.forJob.none} />
      ) : (
        <>
          <ul className="flex flex-col divide-y divide-line rounded-lg border border-line bg-surface">
            {shown.map((m) => (
              <JobRow
                key={m.postingId}
                postingId={m.postingId}
                title={m.title}
                company={m.companyName}
                fit={m.fitScore}
                cv={latest.get(m.postingId)}
                onView={onView}
              />
            ))}
          </ul>
          {!all && items.length > SHOWN && (
            <Button
              variant="ghost"
              className="self-start"
              onClick={() => {
                setAll(true);
              }}
            >
              {fmt(t.forJob.more, { n: items.length - SHOWN })}
            </Button>
          )}
        </>
      )}
    </section>
  );
}

function JobRow({
  postingId,
  title,
  company,
  fit,
  cv,
  onView,
}: {
  postingId: string;
  title: string;
  company: string | null | undefined;
  fit: number | null | undefined;
  cv: CvVersion | undefined;
  onView: (cv: CvVersion) => void;
}) {
  const tailor = useTailor(onView);
  const progress = useWorkProgress(tailor.isPending);
  const ready = cv?.status === 'READY';
  const pending = tailor.isPending || cv?.status === 'PENDING';
  const meta = [
    company,
    fit != null ? fmt(en.matches.fit, { n: Math.round(fit) }) : null,
    ready && cv.atsScore != null ? fmt(t.ats, { n: Math.round(cv.atsScore) }) : null,
  ].filter(Boolean);
  return (
    <li className="flex flex-col gap-3 p-4 sm:flex-row sm:items-center sm:gap-4">
      <div className="min-w-0 flex-1">
        <Link to={`/postings/${postingId}`} className="font-medium break-words text-ink hover:underline">
          {title}
        </Link>
        {meta.length > 0 && <p className="text-sm text-ink-3">{meta.join(' · ')}</p>}
      </div>
      <div className="flex flex-wrap gap-2">
        {ready && (
          <Button
            size="sm"
            variant="primary"
            icon="file"
            onClick={() => {
              onView(cv);
            }}
          >
            {t.view.action}
          </Button>
        )}
        <Button
          size="sm"
          variant={ready ? 'secondary' : 'primary'}
          icon={ready ? undefined : 'file'}
          progress={progress}
          disabled={pending}
          onClick={() => {
            tailor.mutate(postingId);
          }}
        >
          {pending ? en.posting.tailoring : ready ? t.forJob.again : t.forJob.tailor}
        </Button>
      </div>
    </li>
  );
}

/**
 * Tailors a CV for a posting and opens it when it is ready. Tailoring picks from the bullet bank, so
 * lines of the CV the bank lacks are copied there first. 202 PENDING is polled until READY or FAILED.
 */
export function useTailor(onReady: (cv: CvVersion) => void) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [resume] = useResume();
  const profile = useProfile();
  const bank = useSaveToBank(resume, profile.data);
  const copyFirst = bank.pending > 0 && !bank.blocked;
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
