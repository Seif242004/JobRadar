import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { lazy, Suspense, useEffect, useState, type ReactNode } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router';
import { labelOf } from '@/api/common';
import { ingestionApi, type Posting } from '@/api/ingestion';
import { levelOf, matchingApi, type FeedbackKind, type MatchDetail } from '@/api/matching';
import { qk } from '@/api/queryKeys';
import { tailoringApi, type CvVersion } from '@/api/tailoring';
import { AtsComparison } from '@/components/domain/AtsComparison';
import { FitMark } from '@/components/domain/FitMark';
import { FitScore } from '@/components/domain/FitScore';
import { TailoredCvDialog } from '@/components/domain/TailoredCvDialog';
import { Button, ButtonLink, IconButton } from '@/components/ui/Button';
import { LiquidMark, OverflowMenu } from '@/components/ui/Craft';
import { ErrorState } from '@/components/ui/ErrorState';
import { Icon } from '@/components/ui/Icon';
import { Panel } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { resume as resumeText } from '@/i18n/resume';
import { cv as cvText } from '@/i18n/cv';
import { coverLetter as letterText } from '@/i18n/coverLetter';
import { formFill as formText } from '@/i18n/formFill';
import { interview as interviewText } from '@/i18n/interview';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { ApiError, messageOf } from '@/lib/http/errors';
import { useWorkProgress } from '@/lib/motion';
import { daysUntil, formatAgeSince, formatDate, formatDeadline } from '@/lib/time';
import { useActionBar } from '@/lib/useActionBar';
import { useMediaQuery } from '@/lib/useMediaQuery';
import { knownMatch } from '@/features/matches/knownMatch';
import { countMark, editMatches, settled } from '@/features/matches/matchCache';
import { useMatchActions } from '@/features/matches/useMatchActions';
import { languageIn, useHide } from '@/features/matches/hiddenCompanies';
import { markOpened } from '@/features/matches/opened';
import { useTailor } from '@/features/cv-studio/useTailor';
import { useKeys } from '@/features/help/shortcuts';
import { useCanTailorLocally, useCvLibrary, versionName } from '@/features/resume/library';
import { rankVersions, type JobForTailoring } from '@/features/resume/tailor';
import { TailorDialog } from '@/features/resume/TailorDialog';
import { ColdEmailDialog } from '@/features/coldEmail/ColdEmailDialog';
import { ApplicationProgress } from './ApplicationProgress';
import { ApplyPanel } from './ApplyPanel';
import { JobDescription } from './JobDescription';
import { JobSkills } from './JobSkills';
import { SameCompany } from './SameCompany';
import { ScoreBreakdown } from './ScoreBreakdown';
import { shareJob, shareUrl } from './share';
import { addDeadline } from './calendar';
import { neighbours, placeBefore } from './trail';
import { yearsAsked } from './yearsAsked';
import { languagesAsked, licenceAsked, militaryAsked, shiftsAsked } from './asks';

const t = en.posting;

const CoverLetterDialog = lazy(() =>
  import('@/features/coverLetter/CoverLetterDialog').then((m) => ({ default: m.CoverLetterDialog })),
);
const FormFillDialog = lazy(() =>
  import('@/features/formFill/FormFillDialog').then((m) => ({ default: m.FormFillDialog })),
);
const InterviewDialog = lazy(() =>
  import('@/features/interview/InterviewDialog').then((m) => ({ default: m.InterviewDialog })),
);

/** Keyed by the job, so "Next job" starts a fresh page: no dialog or half-asked question carries over. */
export function PostingPage() {
  const { postingId = '' } = useParams();
  return <Job key={postingId} postingId={postingId} />;
}

function Job({ postingId }: { postingId: string }) {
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
  const loaded = posting.isSuccess;
  useEffect(() => {
    if (loaded) markOpened(postingId);
  }, [loaded, postingId]);
  const latestCv = versions.data?.items.find((v) => v.status === 'READY');

  const feedback = useMutation({
    // kind null takes the last action back (an unsave).
    mutationFn: ({ kind }: { kind: FeedbackKind | null }) =>
      kind ? matchingApi.feedback(postingId, kind) : matchingApi.clearFeedback(postingId),
    // Saving and unsaving flip the flag immediately, on every list too; the server call confirms it.
    onMutate: async ({ kind }) => {
      if (kind !== 'SAVED' && kind !== null) return undefined;
      await queryClient.cancelQueries({ queryKey: qk.matches.detail(postingId) });
      const previous = queryClient.getQueryData<MatchDetail>(qk.matches.detail(postingId));
      if (previous)
        queryClient.setQueryData<MatchDetail>(qk.matches.detail(postingId), {
          ...previous,
          feedback: kind,
        });
      editMatches(queryClient, (m) => (m.postingId === postingId ? { ...m, feedback: kind } : m));
      countMark(queryClient, previous?.feedback ?? null, kind);
      return { previous };
    },
    onError: (error, _vars, context) => {
      if (context?.previous) {
        queryClient.setQueryData(qk.matches.detail(postingId), context.previous);
        countMark(queryClient, _vars.kind, context.previous.feedback ?? null);
      }
      toast.show(messageOf(error), 'error');
    },
    onSuccess: () => {
      settled(queryClient, postingId);
    },
  });

  // Back to the page this job was opened from, with its filters and scroll position. In a browser that is
  // one step back in the history; "Next job" replaces its entry, so it stays one step however many were read.
  const from = placeBefore();
  const inHistory = from !== null && ((window.history.state as { idx?: number } | null)?.idx ?? 0) > 0;
  const back = from ?? '/matches';
  const goBack = () => {
    if (inHistory) void navigate(-1);
    else void navigate(back, { viewTransition: true });
  };
  const around = neighbours(postingId);
  const turnTo = (id: string) => void navigate(`/postings/${id}`, { replace: true, viewTransition: true });

  // Skip and Hide act at once and offer Undo, instead of asking first (Doherty threshold, and
  // Nielsen #3: an undo is a better exit than a confirm). The list refreshes behind the toast.
  const { hide } = useMatchActions();
  const dismiss = (kind: 'SKIPPED' | 'HIDDEN') => {
    hide({ postingId, feedback: match.data?.feedback }, kind);
    goBack();
  };

  // A tailored CV opens as soon as it is ready, so the person sees what an employer would get.
  const [viewing, setViewing] = useState<CvVersion | null>(null);
  const tailor = useTailor(setViewing);
  const tailorProgress = useWorkProgress(tailor.isPending);
  // With a one-page CV in the library, tailoring runs on this device: light, shown, and reversible.
  const tailorLocally = useCanTailorLocally();
  const [tailoringHere, setTailoringHere] = useState(false);
  const [emailing, setEmailing] = useState(false);
  const [lettering, setLettering] = useState(false);
  const [filling, setFilling] = useState(false);
  // In the address, so the next-interview card and a reminder can open it straight away.
  const [params, setParams] = useSearchParams();
  const practising = params.has('practise');
  const practise = (on: boolean) =>
    setParams(on ? { practise: '1' } : {}, { replace: true, preventScrollReset: true });
  const bar = useActionBar<HTMLDivElement>(!wide);
  // This page has no Page frame, so it names the tab, the history entry and the app switcher itself.
  const shownJob = posting.data ?? knownMatch(queryClient, postingId);
  const tabName = shownJob
    ? [shownJob.title, shownJob.companyName].filter(Boolean).join(', ')
    : posting.isError
      ? t.notFoundTitle
      : en.nav.matches;
  useEffect(() => {
    document.title = `${tabName} · ${en.app.titleSuffix}`;
  }, [tabName]);

  useKeys({
    j: () => around?.next && turnTo(around.next),
    k: () => around?.prev && turnTo(around.prev),
    s: () => {
      if (match.data) feedback.mutate({ kind: match.data.feedback === 'SAVED' ? null : 'SAVED' });
    },
    x: () => {
      dismiss('HIDDEN');
    },
  });

  const hideAll = useHide();
  const share = async (job: Posting) => {
    try {
      if ((await shareJob(job)) === 'copied') toast.show(t.linkCopied, 'success');
    } catch {
      toast.show(t.shareFailed, 'error');
    }
  };

  if (posting.isError) {
    const gone = posting.error instanceof ApiError && posting.error.status === 404;
    return (
      <div className="mx-auto max-w-5xl px-4 py-8 md:px-8">
        {gone ? (
          <>
            <h1 className="mb-2 text-3xl font-semibold">{t.notFoundTitle}</h1>
            <p className="mb-5 max-w-prose text-ink-2">{t.notFound}</p>
            <div className="flex flex-wrap gap-2">
              <ButtonLink to="/matches" variant="primary">
                {t.back}
              </ButtonLink>
              <ButtonLink to="/applications?tab=tracker">{t.notFoundTracker}</ButtonLink>
            </div>
          </>
        ) : (
          <ErrorState error={posting.error} onRetry={() => void posting.refetch()} />
        )}
      </div>
    );
  }

  const p = posting.data;
  const language = languageIn(p?.title);
  // Until the job itself arrives, its card says enough to open the page with.
  const known = p ? undefined : knownMatch(queryClient, postingId);
  const job = p
    ? {
        title: p.title,
        company: p.companyName ?? '',
        text: [p.title, p.description].filter(Boolean).join('\n'),
      }
    : null;
  const m = match.data;
  const channelLabel = labelOf(t.channels, p?.applyChannel);
  const saved = m?.feedback === 'SAVED';
  const flagged = p ? p.trust.flags.length > 0 || p.trust.lowTrust : false;

  const similar = new URLSearchParams({ band: 'ALL' });
  if (m?.kind) similar.set('kind', m.kind);
  if (m?.field) similar.set('field', m.field);
  const apply = (
    <ApplyPanel
      inBar={!wide}
      postingId={postingId}
      posting={p}
      cvVersionId={latestCv?.id ?? null}
      similar={`/matches?${similar.toString()}`}
    />
  );

  const score = match.isPending ? (
    <Skeleton className="h-48" />
  ) : m ? (
    <div className="handoff">
      <ScoreBreakdown
        match={m}
        keywords={
          latestCv ? { matched: latestCv.matchedKeywords, missing: latestCv.missingKeywords } : undefined
        }
      />
    </div>
  ) : null;

  const progress = <ApplicationProgress postingId={postingId} />;
  const skills = job && <JobSkills job={job} />;

  const description = (
    <section aria-labelledby="desc" className="flex flex-col gap-2">
      <h2 id="desc" className="text-xl font-semibold">
        {t.description}
      </h2>
      {p ? (
        <div className="handoff">
          <JobDescription text={p.description ?? ''} />
        </div>
      ) : (
        <>
          {known?.brief && <p className="text-ink-2">{known.brief}</p>}
          <Skeleton className="h-40" />
        </>
      )}
    </section>
  );

  // One primary action (apply), two quick ones beside it, the rest folded into More (Hick's law).
  const actions = (
    <Panel className="flex flex-col gap-4 p-5">
      <div className="flex items-center gap-4">
        <FitScore fit={m?.fitScore ?? known?.fitScore} loading={match.isPending && !known} size="lg" />
        {channelLabel && <p className="text-sm text-ink-2">{fmt(t.applyVia, { channel: channelLabel })}</p>}
      </div>
      <h2 className="sr-only">{t.actions}</h2>
      {wide && apply}
      <div className="grid grid-cols-[1fr_auto_auto] gap-2 border-t border-line pt-4">
        <Button
          icon="file"
          progress={tailorProgress}
          disabled={tailor.isPending}
          onClick={() => (tailorLocally ? setTailoringHere(true) : tailor.mutate(postingId))}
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
            ...(p && shareUrl(p)
              ? [{ id: 'share', label: t.share, icon: 'share' as const, onSelect: () => void share(p) }]
              : []),
            ...(p?.deadline && Date.parse(p.deadline) > Date.now()
              ? [
                  {
                    id: 'calendar',
                    label: t.addDeadline,
                    icon: 'bell' as const,
                    onSelect: () => addDeadline({ ...p, deadline: p.deadline ?? '' }),
                  },
                ]
              : []),
            { id: 'practise', label: interviewText.menu, icon: 'clock', onSelect: () => practise(true) },
            { id: 'cover-letter', label: letterText.menu, icon: 'pen', onSelect: () => setLettering(true) },
            { id: 'form', label: formText.menu, icon: 'list', onSelect: () => setFilling(true) },
            { id: 'cold-email', label: t.coldEmail, icon: 'mail', onSelect: () => setEmailing(true) },
            { id: 'skip', label: t.skip, icon: 'skip', onSelect: () => dismiss('SKIPPED') },
            { id: 'hide', label: t.hide, icon: 'eyeOff', onSelect: () => dismiss('HIDDEN'), tone: 'danger' },
            ...(language
              ? [
                  {
                    id: 'hide-language',
                    label: fmt(t.hideWord, { word: language }),
                    icon: 'eyeOff' as const,
                    onSelect: () => {
                      void hideAll('word', language);
                      goBack();
                    },
                    tone: 'danger' as const,
                  },
                ]
              : []),
            ...(p?.companyName
              ? [
                  {
                    id: 'hide-company',
                    label: fmt(t.hideCompany, { company: p.companyName }),
                    icon: 'eyeOff' as const,
                    onSelect: () => {
                      void hideAll('company', p.companyName ?? '');
                      goBack();
                    },
                    tone: 'danger' as const,
                  },
                ]
              : []),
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
      <div className="-my-1.5 flex min-h-11 items-center justify-between gap-3">
        <Link
          to={back}
          onClick={(e) => {
            if (!inHistory || e.metaKey || e.ctrlKey || e.shiftKey) return;
            e.preventDefault();
            goBack();
          }}
          className="inline-flex min-h-11 w-fit items-center gap-1 text-sm text-ink-2 hover:text-ink"
        >
          <Icon name="chevronLeft" size={16} />
          {t.backTo[back.split('?')[0] ?? ''] ?? t.back}
        </Link>
        {around && (
          <div className="flex items-center gap-1">
            <span className="figure mr-1 text-xs text-ink-3">
              {fmt(t.jobPosition, { i: around.at, n: around.of })}
            </span>
            <IconButton
              icon="chevronLeft"
              label={t.prevJob}
              size="sm"
              disabled={!around.prev}
              onClick={() => around.prev && turnTo(around.prev)}
            />
            <IconButton
              icon="chevronRight"
              label={t.nextJob}
              size="sm"
              disabled={!around.next}
              onClick={() => around.next && turnTo(around.next)}
            />
          </div>
        )}
      </div>

      <div className="grid gap-8 lg:grid-cols-[minmax(0,1fr)_20rem]">
        <article className="flex min-w-0 flex-col gap-8">
          <header className="flex flex-col gap-2">
            {p ? (
              <>
                <h1
                  className="handoff text-2xl font-semibold md:text-3xl"
                  dir="auto"
                  style={{ viewTransitionName: `posting-${postingId}` }}
                >
                  {p.title}
                </h1>
                <p className="handoff flex flex-wrap items-center gap-x-3 gap-y-1 text-ink-2">
                  <span className="font-medium text-ink">{p.companyName}</span>
                  {m && <FitMark level={levelOf(m)} />}
                </p>
                <JobFacts posting={p} pay={m?.salary} />
              </>
            ) : known ? (
              <>
                <h1
                  className="text-2xl font-semibold md:text-3xl"
                  dir="auto"
                  style={{ viewTransitionName: `posting-${postingId}` }}
                >
                  {known.title}
                </h1>
                <p className="flex flex-wrap items-center gap-x-3 gap-y-1 text-ink-2">
                  <span className="font-medium text-ink">{known.companyName}</span>
                  <FitMark level={levelOf(known)} />
                </p>
                <Skeleton className="h-5 w-1/2" />
              </>
            ) : (
              <>
                <Skeleton className="h-9 w-3/4" />
                <Skeleton className="h-5 w-1/2" />
              </>
            )}
          </header>

          {p?.closedAt && (
            <div className="rounded-md border border-line-strong bg-raised p-4">
              <p className="font-medium text-ink">{fmt(t.closed, { age: formatAgeSince(p.closedAt) })}</p>
              <p className="mt-1 text-sm text-ink-2">{t.closedBody}</p>
            </div>
          )}

          {!wide && actions}
          {!wide && progress}

          {m && !m.eligible && m.ineligibleReason && (
            <p className="rounded-md border border-line-strong bg-raised p-3 text-sm text-ink-2">
              {fmt(t.ineligible, { reason: m.ineligibleReason })}
            </p>
          )}

          {/* On a phone the job itself comes first; what the score is made of follows it. */}
          {wide && score}
          {wide && skills}
          {description}
          {!wide && skills}
          {!wide && score}
          {p?.companyName && <SameCompany postingId={postingId} company={p.companyName} />}
        </article>

        <aside className="flex flex-col gap-4 lg:sticky lg:top-20 lg:self-start">
          {wide && actions}
          {wide && progress}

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
              <Button variant="secondary" icon="pen" className="mt-1 w-fit" onClick={() => setEmailing(true)}>
                {t.coldEmail}
              </Button>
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
                            ? cvText.failed
                            : fmt(cvText.ats, { n: Math.round(v.atsScore ?? 0) })}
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
                        {cvText.view.action}
                      </button>
                    )}
                  </li>
                ))}
              </ul>
            </Panel>
          )}
        </aside>
      </div>

      <TailorDialog postingId={tailoringHere ? postingId : null} onClose={() => setTailoringHere(false)} />
      {p && practising && (
        <Suspense fallback={null}>
          <InterviewDialog posting={p} pay={m?.salary} open onClose={() => practise(false)} />
        </Suspense>
      )}
      {job && filling && (
        <Suspense fallback={null}>
          <BestCvForForm job={job} onClose={() => setFilling(false)} />
        </Suspense>
      )}
      {p && lettering && (
        <Suspense fallback={null}>
          <CoverLetterDialog posting={p} open onClose={() => setLettering(false)} />
        </Suspense>
      )}
      {p && <ColdEmailDialog posting={p} open={emailing} onClose={() => setEmailing(false)} />}
      <TailoredCvDialog
        cv={viewing}
        onClose={() => {
          setViewing(null);
        }}
      />

      {/* Fitts's law on phones: the apply action stays under the thumb, above the bottom bar. */}
      {!wide && (
        <div
          ref={bar}
          className="bar-follow sticky bottom-[var(--bar-h,calc(4rem+env(safe-area-inset-bottom)+var(--vv-lift,0px)))] z-20 -mx-4 border-t border-line bg-surface px-4 py-3 md:bottom-0 md:-mx-8 md:px-8"
        >
          {apply}
        </div>
      )}
    </div>
  );
}

/** The form's boxes from the CV that covers this job best. */
function BestCvForForm({ job, onClose }: { job: JobForTailoring; onClose: () => void }) {
  const versions = useCvLibrary();
  const best = rankVersions(versions, job)[0]?.version;
  return (
    <FormFillDialog
      resume={best?.resume ?? null}
      {...(best && { cvName: versionName(best, versions.indexOf(best), resumeText.library.first) })}
      onClose={onClose}
    />
  );
}

/**
 * The facts people check first (where, how, what level, how fresh): a line or two on a phone, so the
 * description starts higher, and a labelled grid where there is room.
 */
function JobFacts({ posting: p, pay }: { posting: Posting; pay?: string | null | undefined }) {
  const f = en.posting.facts;
  const known = (v: string | null | undefined) => (v && v !== 'UNKNOWN' ? v : null);
  const remote = known(p.remotePolicy);
  const level = known(p.level);
  const type = known(p.jobType);
  const facts: [string, ReactNode, string?][] = [];
  if (p.location) facts.push([f.location, p.location]);
  if (remote) facts.push([f.workStyle, labelOf(en.remote, remote) ?? remote]);
  if (level) facts.push([f.level, labelOf(en.levels, level) ?? level]);
  const years = yearsAsked(p.description);
  if (years) facts.push([f.experience, years]);
  const languages = languagesAsked(p.description);
  if (languages.length) facts.push([f.languages, languages.join(', ')]);
  const shifts = shiftsAsked(p.description);
  if (shifts) facts.push([f.shifts, f.shiftKinds[shifts]]);
  const also = [
    militaryAsked(p.description) ? f.military : '',
    licenceAsked(p.description) ? f.licence : '',
  ].filter(Boolean);
  if (also.length) facts.push([f.also, also.join(', ')]);
  if (type) facts.push([f.type, labelOf(en.jobTypes, type) ?? type]);
  const posted = p.postedAt ?? p.firstSeenAt;
  if (posted) facts.push([f.posted, formatAgeSince(posted)]);
  if (pay) facts.push([f.pay, pay]);
  if (p.deadline) {
    const days = daysUntil(p.deadline);
    const near = days >= 0 && days <= 14;
    facts.push([
      f.deadline,
      `${formatDeadline(p.deadline)}${near ? ` (${formatDate(p.deadline)})` : ''}`,
      'text-deadline sm:text-deadline',
    ]);
  }
  if (facts.length === 0) return null;
  // The last fact fills the rest of its row, so the grid never ends in an empty grey cell.
  const lastSpan = ['sm:col-span-1', 'sm:col-span-3', 'sm:col-span-2'][facts.length % 3];
  return (
    <dl
      aria-label={f.label}
      className="handoff mt-1 flex flex-wrap gap-y-0.5 sm:mt-2 sm:grid sm:grid-cols-3 sm:gap-px sm:overflow-hidden sm:rounded-sm sm:border sm:border-line sm:bg-line"
    >
      {facts.map(([label, value, tone], i) => (
        <div
          key={label}
          className={cn(
            'max-sm:not-last:after:mx-1.5 max-sm:not-last:after:text-ink-3 max-sm:not-last:after:content-["·"]',
            'flex sm:flex-col sm:gap-0.5 sm:bg-surface sm:px-3 sm:py-2',
            i === facts.length - 1 && lastSpan,
          )}
        >
          <dt className="text-xs text-ink-3 max-sm:sr-only">{label}</dt>
          <dd className={cn('text-sm text-ink-2 sm:font-medium sm:text-ink', tone)}>{value}</dd>
        </div>
      ))}
    </dl>
  );
}
