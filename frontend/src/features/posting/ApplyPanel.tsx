import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { applicationsApi, type Application } from '@/api/applications';
import type { Posting } from '@/api/ingestion';
import { qk } from '@/api/queryKeys';
import { Button, ButtonLink, ExternalButtonLink } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { Skeleton } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { messageOf } from '@/lib/http/errors';
import { useMagnetic } from '@/lib/motion';
import { siteName } from '@/lib/siteName';
import { formatAgeSince } from '@/lib/time';

const t = en.posting;

/** Statuses that mean the application has left: the posting page then shows where it stands. */
const PAST_APPLYING = new Set([
  'APPROVED',
  'SENT',
  'APPLIED_MANUALLY',
  'REPLIED',
  'INTERVIEW',
  'OFFER',
  'REJECTED',
  'GHOSTED',
  'WITHDRAWN',
]);

interface Props {
  postingId: string;
  posting: Posting | undefined;
  /** The newest ready tailored CV, attached when an email application is drafted. */
  cvVersionId: string | null;
}

/**
 * The posting page's main action: apply. Most postings are applied to on the company's own site, so
 * the primary button opens that site, and coming back asks whether to track it. One tap then puts
 * it in the tracker as "Applied myself" with a follow-up reminder. An email posting drafts the email
 * for the review queue instead, because JobRadar sends it from the user's Gmail after approval.
 */
export function ApplyPanel({ postingId, posting, cvVersionId }: Props) {
  const queryClient = useQueryClient();
  const toast = useToast();
  // Set when the user opened the apply link, so the page asks whether they finished.
  const [asking, setAsking] = useState(false);
  // Set for the one render after tracking succeeds, so the new status line pulses once.
  const [justTracked, setJustTracked] = useState(false);
  const magnet = useMagnetic<HTMLSpanElement>();

  const tracked = useQuery({
    queryKey: qk.applications.forPosting(postingId),
    queryFn: ({ signal }) => applicationsApi.forPosting(postingId, signal),
  });

  const settle = (application: Application) => {
    queryClient.setQueryData(qk.applications.forPosting(postingId), application);
    void queryClient.invalidateQueries({ queryKey: qk.applications.all });
  };

  const markApplied = useMutation({
    mutationFn: () => applicationsApi.markApplied(postingId),
    onSuccess: (application) => {
      settle(application);
      setAsking(false);
      setJustTracked(true);
      toast.show(t.trackedToast, 'success');
    },
    onError: (error) => toast.show(messageOf(error), 'error'),
  });

  const draft = useMutation({
    mutationFn: () =>
      applicationsApi.propose({ postingId, cvVersionId, channel: posting?.applyChannel ?? null }),
    onSuccess: (application) => {
      settle(application);
      toast.show(t.proposed, 'success');
    },
    onError: (error) => toast.show(messageOf(error), 'error'),
  });

  if (!posting || tracked.isPending) return <Skeleton className="h-10" />;

  const application = tracked.data ?? null;
  const email = posting.applyChannel === 'EMAIL';
  const url = email ? null : (posting.applyUrl ?? null);
  const site = siteName(url);

  // Gone past applying: say where it stands, link to the tracker, keep the posting one tap away.
  if (application && PAST_APPLYING.has(application.status)) {
    const waiting = application.status === 'SENT' || application.status === 'APPLIED_MANUALLY';
    return (
      <div className="flex flex-col gap-3">
        <p
          className={cn(
            'flex items-center gap-2 rounded-sm font-medium text-ink',
            justTracked && 'pulse-confirm',
          )}
          onAnimationEnd={() => {
            setJustTracked(false);
          }}
        >
          <Icon name="check" size={16} className="text-accent-strong" />
          {statusLine(application)}
        </p>
        {waiting && <p className="text-sm text-ink-3">{t.followUpHint}</p>}
        <ButtonLink to="/applications?tab=tracker" icon="briefcase">
          {t.openTracker}
        </ButtonLink>
        {posting.applyUrl && (
          <a
            href={posting.applyUrl}
            target="_blank"
            rel="noopener noreferrer"
            className="inline-flex w-fit items-center gap-1.5 text-sm font-medium text-accent-strong hover:underline"
          >
            {t.openPosting}
            <Icon name="external" size={14} />
          </a>
        )}
      </div>
    );
  }

  const proposed = application?.status === 'PROPOSED';

  if (email) {
    return (
      <div className="flex flex-col gap-2">
        {proposed ? (
          <>
            <p className="text-sm text-ink-2">{t.inQueue}</p>
            <ButtonLink to="/applications" variant="primary" icon="mail">
              {t.reviewEmail}
            </ButtonLink>
          </>
        ) : (
          <Button variant="primary" icon="mail" loading={draft.isPending} onClick={() => draft.mutate()}>
            {t.draftEmail}
          </Button>
        )}
        <AlreadyApplied pending={markApplied.isPending} onClick={() => markApplied.mutate()} />
      </div>
    );
  }

  return (
    <div className="flex flex-col gap-2">
      {proposed && <p className="text-sm text-ink-2">{t.inQueue}</p>}
      {url ? (
        // Magnetic on mouse: the main action leans toward the cursor as it nears.
        <span ref={magnet} className="block transition-transform duration-[var(--duration-base)] ease-out">
          <ExternalButtonLink
            href={url}
            variant="primary"
            icon="external"
            className="w-full"
            onClick={() => {
              setAsking(true);
            }}
          >
            {site ? fmt(t.applyOn, { site }) : t.applyHere}
          </ExternalButtonLink>
        </span>
      ) : null}
      {/* Polite live region: the question appears when the user comes back from the other tab. */}
      <div aria-live="polite">
        {asking ? (
          <div className="flex flex-col gap-3 rounded-md border border-line-strong bg-raised p-3">
            <p className="text-sm font-medium text-ink">
              {site ? fmt(t.didYouApply, { site }) : t.didYouApplyHere}
            </p>
            <div className="grid grid-cols-2 gap-2">
              <Button
                size="sm"
                variant="primary"
                loading={markApplied.isPending}
                onClick={() => markApplied.mutate()}
              >
                {t.trackIt}
              </Button>
              <Button
                size="sm"
                onClick={() => {
                  setAsking(false);
                }}
              >
                {t.notYet}
              </Button>
            </div>
          </div>
        ) : (
          <AlreadyApplied pending={markApplied.isPending} onClick={() => markApplied.mutate()} />
        )}
      </div>
    </div>
  );
}

function AlreadyApplied({ pending, onClick }: { pending: boolean; onClick: () => void }) {
  return (
    <Button variant="ghost" size="sm" icon="check" loading={pending} onClick={onClick}>
      {t.alreadyApplied}
    </Button>
  );
}

function statusLine(a: Application): string {
  switch (a.status) {
    case 'APPROVED':
      return t.statusApproved;
    case 'SENT':
      return a.sentAt ? fmt(t.statusSent, { age: formatAgeSince(a.sentAt) }) : en.applications.statuses.SENT;
    case 'APPLIED_MANUALLY':
      return fmt(t.statusApplied, { age: formatAgeSince(a.sentAt ?? a.updatedAt ?? a.createdAt) });
    case 'WITHDRAWN':
      return t.statusWithdrawn;
    default:
      return fmt(t.statusOutcome, { status: en.applications.statuses[a.status] });
  }
}
