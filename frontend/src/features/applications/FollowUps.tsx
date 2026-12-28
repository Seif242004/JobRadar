import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router';
import { applicationsApi, type DueFollowUp } from '@/api/applications';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { SkeletonList } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt, plural } from '@/i18n/fmt';
import { messageOf, newToServer } from '@/lib/http/errors';
import { FollowUpDialog } from './FollowUpDialog';
import { daysBetween } from './followUpDays';

const t = en.applications;

/** Follow-ups that are due: the user follows up themselves, then marks it here. */
export function FollowUps() {
  const due = useQuery({
    queryKey: qk.applications.followUps,
    queryFn: ({ signal }) => applicationsApi.followUpsDue(signal),
  });
  if (due.isPending) return <SkeletonList rows={3} />;
  if (due.isError) return <ErrorState error={due.error} onRetry={() => void due.refetch()} />;
  return (
    <div className="flex flex-col gap-4">
      <p className="max-w-prose text-ink-2">{t.followUpsLede}</p>
      {due.data.length === 0 ? (
        <EmptyState icon="briefcase" body={t.followUpsEmpty} />
      ) : (
        <ul className="divide-y divide-line rounded-lg border border-line bg-surface">
          {due.data.map((f) => (
            <FollowUpRow key={f.id} f={f} />
          ))}
        </ul>
      )}
    </div>
  );
}

function FollowUpRow({ f }: { f: DueFollowUp }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [writing, setWriting] = useState(false);
  const drop = () =>
    queryClient.setQueryData<DueFollowUp[]>(qk.applications.followUps, (old) =>
      old?.filter((x) => x.id !== f.id),
    );
  const done = useMutation({
    mutationFn: () => applicationsApi.followUpDone(f.id),
    onSuccess: () => {
      drop();
      toast.show(t.followedUp, 'success');
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
    onSettled: () => void queryClient.invalidateQueries({ queryKey: qk.applications.all }),
  });
  const ghost = useMutation({
    mutationFn: () => applicationsApi.setStatus(f.applicationId, 'GHOSTED'),
    onSuccess: () => {
      drop();
      toast.show(fmt(t.moved, { status: t.statuses.GHOSTED }), 'success');
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
    onSettled: () => void queryClient.invalidateQueries({ queryKey: qk.applications.all }),
  });
  const later = useMutation({
    mutationFn: () => applicationsApi.followUpLater(f.id, 3),
    onSuccess: () => {
      drop();
      toast.show(t.snoozed, 'success');
    },
    onError: (e) => toast.show(newToServer(e), 'error'),
  });
  const days = f.daysSinceSent ?? (f.sentAt ? daysBetween(f.sentAt, new Date()) : null);
  return (
    <li className="flex flex-col gap-2 px-4 py-3 sm:flex-row sm:items-start sm:gap-3">
      <div className="min-w-0 flex-1">
        {f.postingId ? (
          <Link to={`/postings/${f.postingId}`} className="font-medium text-ink hover:underline">
            {f.postingTitle ?? f.postingId}
          </Link>
        ) : (
          <span className="font-medium text-ink">{f.postingTitle ?? f.applicationId}</span>
        )}
        <p className="flex flex-wrap gap-x-3 text-sm text-ink-2">
          {f.companyName && <span>{f.companyName}</span>}
          {days !== null && (
            <span className="text-ink-3">
              {days === 0 ? t.followUpDueToday : plural(days, t.followUpDueOne, t.followUpDue)}
            </span>
          )}
        </p>
        {f.ghostSuggested && <p className="mt-1 text-sm text-ink-3">{t.ghostHint}</p>}
      </div>
      <div className="flex shrink-0 flex-wrap gap-1">
        {/* What usually comes next first; on a phone the first two share a row. */}
        <Button size="sm" icon="pen" onClick={() => setWriting(true)}>
          {t.followUpMessage.action}
        </Button>
        <Button size="sm" variant="ghost" icon="check" loading={done.isPending} onClick={() => done.mutate()}>
          {t.markDone}
        </Button>
        <Button size="sm" variant="ghost" loading={later.isPending} onClick={() => later.mutate()}>
          {t.later}
        </Button>
        {f.ghostSuggested && (
          <Button size="sm" variant="ghost" loading={ghost.isPending} onClick={() => ghost.mutate()}>
            {t.markGhosted}
          </Button>
        )}
      </div>
      <FollowUpDialog
        about={writing ? { title: f.postingTitle ?? '', company: f.companyName, sentAt: f.sentAt } : null}
        onClose={() => setWriting(false)}
      />
    </li>
  );
}
