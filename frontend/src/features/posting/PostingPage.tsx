import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { labelOf } from '@/api/common';
import { ingestionApi } from '@/api/ingestion';
import { matchingApi, type FeedbackKind, type MatchDetail } from '@/api/matching';
import { qk } from '@/api/queryKeys';
import { tailoringApi, type CvVersion } from '@/api/tailoring';
import { AtsComparison } from '@/components/domain/AtsComparison';
import { BandMark } from '@/components/domain/BandMark';
import { FitScore } from '@/components/domain/FitScore';
import { TailoredCvDialog } from '@/components/domain/TailoredCvDialog';
import { Button, ButtonLink } from '@/components/ui/Button';
import { LiquidMark, OverflowMenu } from '@/components/ui/Craft';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Icon } from '@/components/ui/Icon';
import { Panel } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { ApiError, messageOf } from '@/lib/http/errors';
import { useWorkProgress } from '@/lib/motion';
import { formatAgeSince, formatDate } from '@/lib/time';
import { useMediaQuery } from '@/lib/useMediaQuery';
import { useTailor } from '@/features/cv-studio/TailorTab';
import { ApplyPanel } from './ApplyPanel';
import { ScoreBreakdown } from './ScoreBreakdown';

const t = en.posting;

export function PostingPage() {
  const { postingId = '' } = useParams();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const toast = useToast();
  // Two columns from 64rem: the actions sit in the side column; below it they follow the title.
  const wide = useMediaQuery('(min-width: 64rem)');

  const posting = useQuery({
    queryKey: qk.posting(postingId),
    queryFn: ({ signal }) => ingestionApi.posting(postingId, signal),
  });
  const match = useQuery({
    queryKey: qk.matches.detail(postingId),
    queryFn: ({ signal }) => matchingApi.detail(postingId, signal),
  });
  const versions = useQuery({
    queryKey: qk.cv.list(postingId),
    queryFn: ({ signal }) => tailoringApi.list({ postingId }, signal),
    refetchInterval: (q) => (q.state.data?.items.some((v) => v.status === 'PENDING') ? 3000 : false),
  });
  const latestCv = versions.data?.items.find((v) => v.status === 'READY');

  const feedback = useMutation({
    // kind null takes the last action back (an unsave).
    mutationFn: ({ kind }: { kind: FeedbackKind | null }) =>
      kind ? matchingApi.feedback(postingId, kind) : matchingApi.clearFeedback(postingId),
    // Saving and unsaving flip the flag immediately; the server call confirms it.
    onMutate: async ({ kind }) => {
      if (kind !== 'SAVED' && kind !== null) return undefined;
      await queryClient.cancelQueries({ queryKey: qk.matches.detail(postingId) });
      const previous = queryClient.getQueryData<MatchDetail>(qk.matches.detail(postingId));
      if (previous)
        queryClient.setQueryData<MatchDetail>(qk.matches.detail(postingId), {
          ...previous,
          feedback: kind,
        });
      return { previous };
    },
    onError: (error, _vars, context) => {
      if (context?.previous) queryClient.setQueryData(qk.matches.detail(postingId), context.previous);
      toast.show(messageOf(error), 'error');
    },
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: qk.matches.all });
    },
  });

  // Skip and Hide act at once and offer Undo, instead of asking first (Doherty threshold, and
  // Nielsen #3: an undo is a better exit than a confirm). The list refreshes behind the toast.
  const dismiss = (kind: 'SKIPPED' | 'HIDDEN') => {
    feedback.mutate({ kind });
    void navigate('/matches', { viewTransition: true });
    toast.show(kind === 'HIDDEN' ? t.hiddenToast : t.skippedToast, 'info', {
      durationMs: 7000,
      action: {
        label: en.app.undo,
        onClick: () => {
          void matchingApi
            .clearFeedback(postingId)
            .then(() => queryClient.invalidateQueries({ queryKey: qk.matches.all }))
            .catch((error: unknown) => {
              toast.show(messageOf(error), 'error');
            });
        },
      },
    });
  };

  // A tailored CV opens as soon as it is ready, so the person sees what an employer would get.
  const [viewing, setViewing] = useState<CvVersion | null>(null);
  const tailor = useTailor(setViewing);
  const tailorProgress = useWorkProgress(tailor.isPending);

  if (posting.isError) {
    const gone = posting.error instanceof ApiError && posting.error.status === 404;
    return (
      <div className="mx-auto max-w-5xl px-4 py-8 md:px-8">
        {gone ? (
          <EmptyState body={t.notFound} action={<ButtonLink to="/matches">{t.back}</ButtonLink>} />
        ) : (
          <ErrorState error={posting.error} onRetry={() => void posting.refetch()} />
        )}
      </div>
    );
  }

  const p = posting.data;
  const m = match.data;
  const channelLabel = labelOf(t.channels, p?.applyChannel);
  const saved = m?.feedback === 'SAVED';
  const flagged = p ? p.trust.flags.length > 0 || p.trust.lowTrust : false;

  const apply = <ApplyPanel postingId={postingId} posting={p} cvVersionId={latestCv?.id ?? null} />;

  // One primary action (apply), two quick ones beside it, the rest folded into More (Hick's law).
  const actions = (
    <Panel className="flex flex-col gap-4 p-5">
      <div className="flex items-center gap-4">
        <FitScore fit={m?.fitScore} loading={match.isPending} size="lg" />
        {channelLabel && <p className="text-sm text-ink-2">{fmt(t.applyVia, { channel: channelLabel })}</p>}
      </div>
      <h2 className="sr-only">{t.actions}</h2>
      {wide && apply}
      <div className="grid grid-cols-[1fr_auto_auto] gap-2 border-t border-line pt-4">
        <Button
          icon="file"
          progress={tailorProgress}
          disabled={tailor.isPending}
          onClick={() => tailor.mutate(postingId)}
        >
          {tailor.isPending ? t.tailoring : t.tailor}
        </Button>
        <Button
          aria-pressed={saved}
          aria-label={saved ? t.unsave : t.save}
          title={saved ? t.unsave : t.save}
          onClick={() => {
            feedback.mutate({ kind: saved ? null : 'SAVED' });
          }}
        >
          <LiquidMark on={saved} />
          <span className="max-sm:sr-only">{saved ? t.savedDone : t.save}</span>
        </Button>
        <OverflowMenu
          label={t.more}
          items={[
            {
              id: 'copilot',
              label: t.askCopilot,
              icon: 'chat',
              onSelect: () => void navigate(`/copilot?postingId=${encodeURIComponent(postingId)}`),
            },
            { id: 'skip', label: t.skip, icon: 'skip', onSelect: () => dismiss('SKIPPED') },
            { id: 'hide', label: t.hide, icon: 'eyeOff', onSelect: () => dismiss('HIDDEN'), tone: 'danger' },
          ]}
        >
          <span className="sr-only">{t.more}</span>
          <span aria-hidden className="text-lg leading-none">
            ⋯
          </span>
        </OverflowMenu>
      </div>
    </Panel>
  );

  return (
    <div className="mx-auto flex w-full max-w-6xl flex-col gap-6 px-4 py-6 md:px-8 md:py-8">
      <Link to="/matches" className="inline-flex w-fit items-center gap-1 text-sm text-ink-2 hover:text-ink">
        <Icon name="chevronLeft" size={16} />
        {t.back}
      </Link>

      <div className="grid gap-8 lg:grid-cols-[minmax(0,1fr)_20rem]">
        <article className="flex min-w-0 flex-col gap-8">
          <header className="flex flex-col gap-2">
            {p ? (
              <>
                <h1
                  className="handoff text-2xl font-semibold md:text-3xl"
                  style={{ viewTransitionName: `posting-${postingId}` }}
                >
                  {p.title}
                </h1>
                <p className="handoff flex flex-wrap gap-x-4 gap-y-1 text-ink-2">
                  <span className="font-medium text-ink">{p.companyName}</span>
                  {p.location && <span>{p.location}</span>}
                  {p.remotePolicy && p.remotePolicy !== 'UNKNOWN' && (
                    <span>{labelOf(en.remote, p.remotePolicy)}</span>
                  )}
                  {p.level && p.level !== 'UNKNOWN' && <span>{labelOf(en.levels, p.level)}</span>}
                  {p.jobType && p.jobType !== 'UNKNOWN' && <span>{labelOf(en.jobTypes, p.jobType)}</span>}
                </p>
                <p className="handoff figure flex flex-wrap gap-x-4 text-xs text-ink-3">
                  {p.firstSeenAt && <span>{fmt(t.firstSeen, { age: formatAgeSince(p.firstSeenAt) })}</span>}
                  {p.postedAt && <span>{fmt(t.postedAt, { age: formatAgeSince(p.postedAt) })}</span>}
                  {p.deadline && (
                    <span className="text-deadline">{fmt(t.deadline, { date: formatDate(p.deadline) })}</span>
                  )}
                  {m && <BandMark band={m.band} />}
                </p>
              </>
            ) : (
              <>
                <Skeleton className="h-9 w-3/4" />
                <Skeleton className="h-5 w-1/2" />
              </>
            )}
          </header>

          {!wide && actions}

          {m && !m.eligible && m.ineligibleReason && (
            <p className="rounded-md border border-line-strong bg-raised p-3 text-sm text-ink-2">
              {fmt(t.ineligible, { reason: m.ineligibleReason })}
            </p>
          )}

          {match.isPending ? (
            <Skeleton className="h-48" />
          ) : m ? (
            <div className="handoff">
              <ScoreBreakdown
                match={m}
                keywords={
                  latestCv
                    ? { matched: latestCv.matchedKeywords, missing: latestCv.missingKeywords }
                    : undefined
                }
              />
            </div>
          ) : null}

          <section aria-labelledby="desc" className="flex flex-col gap-2">
            <h2 id="desc" className="text-xl font-semibold">
              {t.description}
            </h2>
            {p ? (
              <div className="handoff max-w-prose leading-7 whitespace-pre-line text-ink-2">
                {p.description}
              </div>
            ) : (
              <Skeleton className="h-40" />
            )}
          </section>
        </article>

        <aside className="flex flex-col gap-4 lg:sticky lg:top-20 lg:self-start">
          {wide && actions}

          {p && p.contactEmails.length > 0 && (
            <Panel className="flex flex-col gap-2 p-5">
              <h2 className="font-sans text-base font-semibold tracking-normal">{t.emailTitle}</h2>
              <p className="text-sm text-ink-3">{t.emailLede}</p>
              <ul className="flex flex-col gap-1.5 text-sm">
                {p.contactEmails.map((address) => (
                  <li key={address}>
                    <a
                      href={`mailto:${address}?subject=${encodeURIComponent(fmt(t.emailSubject, { title: p.title }))}`}
                      className="inline-flex items-center gap-1.5 font-medium break-all text-accent-strong hover:underline"
                    >
                      <Icon name="mail" size={14} />
                      {address}
                    </a>
                  </li>
                ))}
              </ul>
            </Panel>
          )}

          {p && flagged && (
            <Panel className="flex flex-col gap-2 border-warm/50 p-5">
              <h2 className="flex items-center gap-2 font-sans text-base font-semibold tracking-normal text-warm">
                <Icon name="flag" size={16} />
                {t.trustTitle}
              </h2>
              <p className="text-sm text-ink-3">
                {fmt(t.trustScore, { n: Math.round(p.trust.score * 100) })}
              </p>
              <ul className="flex list-disc flex-col gap-1 pl-5 text-sm text-ink-2">
                {p.trust.flags.map((f) => (
                  <li key={f}>
                    {(t.trustFlags as Record<string, string | undefined>)[f] ??
                      fmt(t.trustUnknownFlag, { flag: f })}
                  </li>
                ))}
              </ul>
            </Panel>
          )}

          <Panel className="flex flex-col gap-3 p-5" id="ats">
            <h2 className="font-sans text-base font-semibold tracking-normal">{t.atsTitle}</h2>
            <AtsComparison postingId={postingId} />
          </Panel>

          {versions.data && versions.data.items.length > 0 && (
            <Panel className="flex flex-col gap-2 p-5">
              <h2 className="font-sans text-base font-semibold tracking-normal">{t.versions}</h2>
              <ul className="flex flex-col gap-2 text-sm">
                {versions.data.items.map((v) => (
                  <li key={v.id} className="flex items-center justify-between gap-2">
                    <span className="flex items-baseline gap-2 text-ink-2">
                      <span className={v.status === 'READY' ? 'figure' : undefined}>
                        {v.status === 'PENDING'
                          ? t.tailoring
                          : v.status === 'FAILED'
                            ? en.cv.failed
                            : fmt(en.cv.ats, { n: Math.round(v.atsScore ?? 0) })}
                      </span>
                      {v.createdAt && (
                        <>
                          <span aria-hidden className="text-ink-3">
                            ·
                          </span>
                          <span className="figure text-xs text-ink-3">{formatAgeSince(v.createdAt)}</span>
                        </>
                      )}
                    </span>
                    {v.status === 'READY' && (
                      <button
                        type="button"
                        className="inline-flex items-center gap-1 font-medium text-accent-strong hover:underline"
                        onClick={() => {
                          setViewing(v);
                        }}
                      >
                        <Icon name="file" size={14} />
                        {en.cv.view.action}
                      </button>
                    )}
                  </li>
                ))}
              </ul>
            </Panel>
          )}
        </aside>
      </div>

      <TailoredCvDialog
        cv={viewing}
        onClose={() => {
          setViewing(null);
        }}
      />

      {/* Fitts's law on phones: the apply action stays under the thumb, above the bottom bar. */}
      {!wide && (
        <div className="sticky bottom-[calc(4rem+env(safe-area-inset-bottom))] z-20 -mx-4 border-t border-line bg-surface px-4 py-3 md:bottom-0 md:-mx-8 md:px-8">
          {apply}
        </div>
      )}
    </div>
  );
}
