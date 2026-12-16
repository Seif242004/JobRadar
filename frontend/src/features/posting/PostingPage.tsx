import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { applicationsApi } from '@/api/applications';
import { labelOf } from '@/api/common';
import { ingestionApi } from '@/api/ingestion';
import { matchingApi, type FeedbackKind, type MatchDetail } from '@/api/matching';
import { qk } from '@/api/queryKeys';
import { tailoringApi } from '@/api/tailoring';
import { AtsComparison } from '@/components/domain/AtsComparison';
import { BandMark } from '@/components/domain/BandMark';
import { FitScore } from '@/components/domain/FitScore';
import { PdfLink } from '@/components/domain/PdfLink';
import { Button, ButtonLink } from '@/components/ui/Button';
import { Dialog } from '@/components/ui/Dialog';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Icon } from '@/components/ui/Icon';
import { Panel } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { ApiError, messageOf } from '@/lib/http/errors';
import { formatAgeSince, formatDate } from '@/lib/time';
import { ScoreBreakdown } from './ScoreBreakdown';

const t = en.posting;

export function PostingPage() {
  const { postingId = '' } = useParams();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [hideOpen, setHideOpen] = useState(false);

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
    onSuccess: (_data, { kind }) => {
      void queryClient.invalidateQueries({ queryKey: qk.matches.all });
      if (kind === 'SKIPPED' || kind === 'HIDDEN') void navigate('/matches');
    },
  });

  const tailor = useMutation({
    // 202 PENDING is polled until the version is READY or FAILED.
    mutationFn: () => tailoringApi.tailorAndWait(postingId),
    onSuccess: (cv) => {
      void queryClient.invalidateQueries({ queryKey: qk.cv.all });
      if (cv.status === 'READY') toast.show(fmt(t.tailored, { n: Math.round(cv.atsScore ?? 0) }), 'success');
      else if (cv.status === 'FAILED') toast.show(cv.error ?? en.cv.failed, 'error');
      else toast.show(t.tailorStillRunning, 'info');
    },
    onError: (error) => toast.show(messageOf(error), 'error'),
  });

  const propose = useMutation({
    mutationFn: () =>
      applicationsApi.propose({
        postingId,
        cvVersionId: latestCv?.id ?? null,
        channel: posting.data?.applyChannel ?? null,
      }),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: qk.applications.all });
      toast.show(t.proposed, 'success');
    },
    onError: (error) => toast.show(messageOf(error), 'error'),
  });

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
                <h1 className="text-2xl font-semibold md:text-3xl">{p.title}</h1>
                <p className="flex flex-wrap gap-x-4 gap-y-1 text-ink-2">
                  <span className="font-medium text-ink">{p.companyName}</span>
                  {p.location && <span>{p.location}</span>}
                  {p.remotePolicy && p.remotePolicy !== 'UNKNOWN' && (
                    <span>{labelOf(en.remote, p.remotePolicy)}</span>
                  )}
                  {p.level && p.level !== 'UNKNOWN' && <span>{labelOf(en.levels, p.level)}</span>}
                  {p.jobType && p.jobType !== 'UNKNOWN' && <span>{labelOf(en.jobTypes, p.jobType)}</span>}
                </p>
                <p className="flex flex-wrap gap-x-4 text-sm text-ink-3">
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

          {m && !m.eligible && m.ineligibleReason && (
            <p className="rounded-md border border-line-strong bg-raised p-3 text-sm text-ink-2">
              {fmt(t.ineligible, { reason: m.ineligibleReason })}
            </p>
          )}

          {match.isPending ? (
            <Skeleton className="h-48" />
          ) : m ? (
            <ScoreBreakdown
              match={m}
              keywords={
                latestCv
                  ? { matched: latestCv.matchedKeywords, missing: latestCv.missingKeywords }
                  : undefined
              }
            />
          ) : null}

          <section aria-labelledby="desc" className="flex flex-col gap-2">
            <h2 id="desc" className="text-xl font-semibold">
              {t.description}
            </h2>
            {p ? (
              <div className="max-w-prose leading-7 whitespace-pre-line text-ink-2">{p.description}</div>
            ) : (
              <Skeleton className="h-40" />
            )}
          </section>
        </article>

        <aside className="flex flex-col gap-4 lg:sticky lg:top-20 lg:self-start">
          <Panel className="flex flex-col gap-4 p-5">
            <div className="flex items-center gap-4">
              <FitScore fit={m?.fitScore} size="lg" />
              {channelLabel && (
                <p className="text-sm text-ink-2">{fmt(t.applyVia, { channel: channelLabel })}</p>
              )}
            </div>
            <h2 className="sr-only">{t.actions}</h2>
            <div className="flex flex-col gap-2">
              <Button
                variant="primary"
                icon="file"
                loading={tailor.isPending}
                onClick={() => tailor.mutate()}
              >
                {tailor.isPending ? t.tailoring : t.tailor}
              </Button>
              <Button icon="briefcase" loading={propose.isPending} onClick={() => propose.mutate()}>
                {t.propose}
              </Button>
              <ButtonLink to={`/copilot?postingId=${encodeURIComponent(postingId)}`} icon="chat">
                {t.askCopilot}
              </ButtonLink>
              <div className="grid grid-cols-3 gap-2">
                <Button
                  size="sm"
                  icon="bookmark"
                  aria-pressed={saved}
                  onClick={() => {
                    feedback.mutate({ kind: saved ? null : 'SAVED' });
                  }}
                >
                  {saved ? t.savedDone : t.save}
                </Button>
                <Button
                  size="sm"
                  icon="skip"
                  onClick={() => {
                    feedback.mutate({ kind: 'SKIPPED' });
                  }}
                >
                  {t.skip}
                </Button>
                <Button
                  size="sm"
                  icon="eyeOff"
                  onClick={() => {
                    setHideOpen(true);
                  }}
                >
                  {t.hide}
                </Button>
              </div>
            </div>
            {p?.applyUrl && (
              <a
                href={p.applyUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="inline-flex items-center gap-1.5 text-sm font-medium text-accent-strong hover:underline"
              >
                {t.openPosting}
                <Icon name="external" size={14} />
              </a>
            )}
          </Panel>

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
                    <span className="text-ink-2">
                      {v.status === 'PENDING'
                        ? t.tailoring
                        : v.status === 'FAILED'
                          ? en.cv.failed
                          : fmt(en.cv.ats, { n: Math.round(v.atsScore ?? 0) })}
                      {v.createdAt && <span className="ml-2 text-ink-3">{formatAgeSince(v.createdAt)}</span>}
                    </span>
                    {v.status === 'READY' && <PdfLink cv={v} label={t.downloadPdf} />}
                  </li>
                ))}
              </ul>
            </Panel>
          )}
        </aside>
      </div>

      <Dialog
        open={hideOpen}
        onClose={() => {
          setHideOpen(false);
        }}
        title={t.hideTitle}
        footer={
          <>
            <Button
              onClick={() => {
                setHideOpen(false);
              }}
            >
              {en.app.cancel}
            </Button>
            <Button
              variant="primary"
              loading={feedback.isPending}
              onClick={() => {
                feedback.mutate({ kind: 'HIDDEN' });
                setHideOpen(false);
              }}
            >
              {t.hideConfirm}
            </Button>
          </>
        }
      >
        <p>{t.hideBody}</p>
      </Dialog>
    </div>
  );
}
