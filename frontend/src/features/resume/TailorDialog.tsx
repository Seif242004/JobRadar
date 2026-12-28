import { useQuery } from '@tanstack/react-query';
import { useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router';
import { ingestionApi } from '@/api/ingestion';
import { tailoringApi } from '@/api/tailoring';
import { qk } from '@/api/queryKeys';
import { PdfButton } from '@/components/domain/PdfButton';
import { Button } from '@/components/ui/Button';
import { Dialog } from '@/components/ui/Dialog';
import { Disclosure } from '@/components/ui/Disclosure';
import { Select } from '@/components/ui/Field';
import { useToast } from '@/components/ui/toastContext';
import { ai as aiText } from '@/i18n/ai';
import { en } from '@/i18n/en';
import { resume as resumeText } from '@/i18n/resume';
import { review as reviewText } from '@/i18n/review';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { whyNoAnswer, worthAnotherTry, type NoAnswer } from '@/lib/noAnswer';
import { addSkill } from './addSkill';
import { review } from './coach/review';
import { useCvLibrary, versionName, type CvVersionEntry } from './library';
import { loadOriginalOf, onOriginalChange, type OriginalFile } from './originalFile';
import { withRead } from './model';
import { PdfPages } from './PdfPages';
import type { CvPage } from './page/makePage';
import { useCvPage } from './page/useCvPage';
import { useOnePage } from './useOnePage';
import type { LeftOut } from './onePage';
import { cvFileName } from './fileName';
import { deliverFile } from '@/lib/files/deliver';
import { WORD_TYPE } from './word/writeWord';
import { saveResume } from './storage';
import {
  asWritten,
  planRequestOf,
  rankVersions,
  tailorResume,
  type JobForTailoring,
  type TailorChange,
} from './tailor';

const t = resumeText.tailor;
const ats = resumeText.ats;
/** A CV under this is worth fixing before it is sent anywhere. */
const WEAK = 80;

/** The person's choice to let the AI read the CV being tailored, remembered on this device. */
const AI_KEY = 'jobradar.tailor.ai';
const aiChosen = () => {
  try {
    return localStorage.getItem(AI_KEY) === 'on';
  } catch {
    return false;
  }
};
const rememberAi = (on: boolean) => {
  try {
    localStorage.setItem(AI_KEY, on ? 'on' : 'off');
  } catch {
    // A browser that will not store it simply asks again next time.
  }
};

const blobs = new WeakMap<CvPage, Blob>();
/** The page as a file to share; one page gives one file, so a tap never waits for it. */
function blobOf(page: CvPage | null): Blob | null {
  if (!page) return null;
  const blob = blobs.get(page) ?? new Blob([page.bytes], { type: 'application/pdf' });
  blobs.set(page, blob);
  return blob;
}

/**
 * Tailors one of the person's own one-page CVs to a job, on this device. It picks the CV that fits
 * the job best, changes little (skills order, the summary's target, a stronger line from Main), shows
 * every change, and keeps the original one tap away.
 */
export function TailorDialog({ postingId, onClose }: { postingId: string | null; onClose: () => void }) {
  const posting = useQuery({
    queryKey: qk.posting(postingId ?? ''),
    queryFn: ({ signal }) => ingestionApi.posting(postingId ?? '', signal),
    enabled: postingId !== null,
  });
  const versions = useCvLibrary();
  const toast = useToast();
  const p = posting.data;
  const job = useMemo<JobForTailoring | null>(
    () =>
      p
        ? {
            title: p.title,
            company: p.companyName ?? '',
            text: [p.title, p.level, p.jobType, p.description].filter(Boolean).join('\n'),
          }
        : null,
    [p],
  );
  const pages = useMemo(() => (job ? rankVersions(versions, job) : []), [versions, job]);
  const [chosen, setChosen] = useState<string | null>(null);
  const base = (pages.find((r) => r.version.id === chosen) ?? pages[0])?.version;
  const main = versions.find((v) => v.kind === 'main')?.resume ?? null;
  const [ai, setAi] = useState(aiChosen);
  const planBody = useMemo(() => (base?.resume && job ? planRequestOf(base.resume, job) : null), [base, job]);
  const plan = useQuery({
    queryKey: ['cv-plan', base?.id ?? '', postingId ?? '', JSON.stringify(planBody)],
    queryFn: ({ signal }) =>
      planBody ? tailoringApi.cvPlan(planBody, signal) : Promise.reject(new Error('no CV')),
    enabled: ai && planBody !== null,
    retry: false,
    staleTime: Infinity,
  });
  const planData = ai ? (plan.data ?? null) : null;
  const toTailor = useMemo(
    () => (base?.resume && job ? { base: base.resume, main, job, plan: planData } : null),
    [base, main, job, planData],
  );
  const original = useVersionFile(base);
  const fitted = useOnePage(toTailor, original);
  // What it says comes at once; the page follows, and with it whatever had to be left out.
  const quick = useMemo(
    () => (toTailor ? tailorResume(toTailor.base, toTailor.main, toTailor.job, toTailor.plan) : null),
    [toTailor],
  );
  const tailored = fitted.busy ? quick : (fitted.made ?? quick);
  const tailoredName = cvFileName(tailored?.resume.name, p?.companyName);
  const chooseAi = (on: boolean) => {
    rememberAi(on);
    setAi(on);
  };
  /** A skill the person says they have goes into the CV itself, so every later job finds it too. */
  const add = (term: string) => {
    const before = base?.resume;
    if (!before || !job) return;
    const skill = asWritten(term, job.text);
    if (!saveResume(withRead(addSkill(before, term, job.text), before))) {
      toast.show(resumeText.saveFailed, 'error', { durationMs: 10000 });
      return;
    }
    toast.show(fmt(ats.added, { skill }), 'success', {
      action: { label: en.app.undo, onClick: () => saveResume(before) },
    });
  };
  const baseScore = useMemo(() => (base?.resume ? review(base.resume).score : 100), [base]);
  const [view, setView] = useState<'tailored' | 'original'>('tailored');
  const nameOf = (v: CvVersionEntry) => versionName(v, versions.indexOf(v), resumeText.library.first);

  // The files are made as soon as the CV is on screen, so a tap can open the iPhone share sheet. The
  // tailored PDF keeps the look of the person's own file, with only the changed lines set anew.
  const basePage = useCvPage(base?.resume ?? null, original);
  const baseName = cvFileName(base?.resume.name, 'CV');
  const shown =
    view === 'tailored'
      ? { page: fitted.made?.page ?? null, failed: fitted.failed && !fitted.busy }
      : basePage;

  const open = postingId !== null;
  return (
    <Dialog
      open={open}
      onClose={onClose}
      title={t.title}
      wide
      footer={
        tailored &&
        (view === 'original' ? (
          <PdfButton
            variant="primary"
            icon="download"
            title={t.useOriginalHint}
            filename={basePage.page?.untouched && original ? original.name : baseName}
            blob={blobOf(basePage.page)}
            disabled={!basePage.page}
          >
            {t.useOriginal}
          </PdfButton>
        ) : (
          <>
            <Button
              variant="ghost"
              icon="file"
              aria-label={t.wordLong}
              disabled={!fitted.made || fitted.busy}
              onClick={() => {
                if (!fitted.made) return;
                void deliverFile(
                  new Blob([fitted.made.word], { type: WORD_TYPE }),
                  tailoredName.replace(/\.pdf$/, '.docx'),
                ).then((how) => {
                  if (how === 'needs-tap') toast.show(t.again);
                });
              }}
            >
              {t.word}
            </Button>
            <PdfButton
              variant="primary"
              icon="download"
              filename={tailoredName}
              blob={blobOf(fitted.made?.page ?? null)}
              disabled={!fitted.made || fitted.busy}
            >
              {t.download}
            </PdfButton>
          </>
        ))
      }
    >
      {!p ? (
        <p className="text-sm text-ink-3" role="status">
          {t.loading}
        </p>
      ) : !base || !tailored ? (
        <div className="flex flex-col gap-3">
          <p className="text-ink-2">{t.noCv}</p>
          <Link to="/cv" className="w-fit font-medium text-accent-strong hover:underline" onClick={onClose}>
            {t.openStudio}
          </Link>
        </div>
      ) : (
        <div className="flex flex-col gap-5">
          <div className="flex flex-col gap-1">
            <p className="font-medium text-ink">{[p.title, p.companyName].filter(Boolean).join(' · ')}</p>
            <p className="figure text-sm text-ink-2">
              {tailored.coverageBefore === tailored.coverageAfter
                ? fmt(t.coverageSame, { n: tailored.coverageAfter })
                : fmt(t.coverageChange, { before: tailored.coverageBefore, after: tailored.coverageAfter })}
            </p>
          </div>

          {pages.length > 1 && (
            <label className="flex flex-col gap-1.5 text-sm font-medium text-ink sm:max-w-xs">
              {t.basedOn}
              <Select value={base.id} onChange={(e) => setChosen(e.target.value)}>
                {pages.map((r) => (
                  <option key={r.version.id} value={r.version.id}>
                    {`${nameOf(r.version)} · ${fmt(t.coverage, { n: r.coverage })}`}
                  </option>
                ))}
              </Select>
            </label>
          )}

          {baseScore < WEAK && (
            <p className="text-sm text-ink-2">
              {fmt(t.weak, { score: baseScore })}{' '}
              <Link to="/cv" className="font-medium text-ink underline underline-offset-2">
                {t.weakFix}
              </Link>
            </p>
          )}

          <div
            role="group"
            aria-label={t.title}
            className="grid grid-cols-2 rounded-sm border border-line-strong p-0.5 sm:w-72"
          >
            {(['tailored', 'original'] as const).map((v) => (
              <button
                key={v}
                type="button"
                aria-pressed={view === v}
                onClick={() => setView(v)}
                className={cn(
                  'h-9 rounded-xs text-sm font-medium transition-colors duration-[var(--duration-fast)]',
                  view === v ? 'bg-line-strong text-ink' : 'text-ink-2 hover:text-ink',
                )}
              >
                {t.view[v]}
              </button>
            ))}
          </div>
          {shown.failed && <p className="text-sm text-ink-3">{reviewText.page.failed}</p>}
          {shown.page ? (
            <PdfPages bytes={shown.page.bytes} label={t.view[view]} />
          ) : (
            !shown.failed && (
              <div className="aspect-[1/1.414] animate-pulse rounded-sm border border-line bg-raised" />
            )
          )}

          {!fitted.busy && fitted.made && fitted.made.page.pages > 1 && (
            <p className="text-sm text-ink-2" role="status">
              {t.stillLong}
            </p>
          )}
          {!fitted.busy && fitted.made && <LeftOutList items={fitted.made.leftOut} />}

          <Changes changes={tailored.changes} />

          {tailored.missing.length > 0 && (
            <section className="flex flex-col gap-1.5" aria-labelledby="tailor-missing">
              <h3 id="tailor-missing" className="text-sm font-medium text-ink-2">
                {t.missingTitle}
              </h3>
              {base.active ? (
                <ul className="flex flex-wrap gap-2">
                  {tailored.missing.slice(0, 10).map((k) => (
                    <li key={k}>
                      <Button size="sm" icon="plus" title={ats.have} onClick={() => add(k)}>
                        {asWritten(k, job?.text ?? '')}
                      </Button>
                    </li>
                  ))}
                </ul>
              ) : (
                <p className="text-sm text-ink">
                  {tailored.missing
                    .slice(0, 10)
                    .map((k) => asWritten(k, job?.text ?? ''))
                    .join(', ')}
                </p>
              )}
              <p className="text-sm text-ink-3">{base.active ? t.missingPress : t.missingHint}</p>
            </section>
          )}

          <AiRow
            on={ai}
            state={plan.isFetching ? 'working' : plan.isError ? 'none' : plan.data ? 'done' : 'idle'}
            why={plan.isError ? whyNoAnswer(plan.error) : null}
            onRetry={() => void plan.refetch()}
            model={plan.data?.model ?? null}
            summaryKept={plan.data?.notes.includes('summary-rejected') ?? false}
            onChange={chooseAi}
          />

          <Disclosure
            className="border-t border-line text-sm"
            summaryClass="font-medium text-ink-2"
            summary={t.howTitle}
          >
            <p className="max-w-prose pb-2 text-ink-3">{t.how}</p>
          </Disclosure>
        </div>
      )}
    </Dialog>
  );
}

/**
 * The AI's part, chosen by the person: off until they turn it on, because it sends this CV (never
 * the Main CV) to the AI model. The rules always run, and alone when the AI is off or gives no answer.
 */
function AiRow({
  on,
  state,
  why,
  onRetry,
  model,
  summaryKept,
  onChange,
}: {
  on: boolean;
  state: 'idle' | 'working' | 'none' | 'done';
  /** Why the AI gave nothing. */
  why: NoAnswer | null;
  onRetry: () => void;
  model: string | null;
  summaryKept: boolean;
  onChange: (on: boolean) => void;
}) {
  if (!on) {
    return (
      <div className="flex items-center justify-between gap-3 rounded-md bg-raised py-2.5 pr-2.5 pl-3">
        <p className="text-sm text-ink-2">{t.ai.offHint}</p>
        <Button size="sm" variant="secondary" className="shrink-0" onClick={() => onChange(true)}>
          {t.ai.turnOn}
        </Button>
      </div>
    );
  }
  const line =
    state === 'working'
      ? t.ai.working
      : state === 'none' && why
        ? `${aiText.noAnswer[why]} ${t.ai.instead}`
        : state === 'done'
          ? fmt(t.ai.done, { model: model ?? 'AI' }) + (summaryKept ? ` ${t.ai.summaryKept}` : '')
          : t.ai.working;
  return (
    <div className="flex items-center justify-between gap-3 text-sm">
      <p className="text-ink-2" role="status">
        {line}
      </p>
      {state === 'none' && why && worthAnotherTry(why) ? (
        <Button size="sm" className="shrink-0" onClick={onRetry}>
          {aiText.tryAgain}
        </Button>
      ) : (
        <Button variant="ghost" className="shrink-0" onClick={() => onChange(false)}>
          {t.ai.turnOff}
        </Button>
      )}
    </div>
  );
}

/** What had to go so the CV stays on one page, so nothing goes unseen. */
function LeftOutList({ items }: { items: LeftOut[] }) {
  if (items.length === 0) return null;
  return (
    <section className="flex flex-col gap-2" aria-labelledby="tailor-left-out">
      <h3 id="tailor-left-out" className="text-sm font-medium text-ink-2">
        {t.leftOutTitle}
      </h3>
      <ul className="flex flex-col divide-y divide-line rounded-sm border border-line">
        {items.map((x, i) => (
          <li key={i} className="flex flex-col gap-1 px-3 py-2.5 text-sm">
            <p className="font-medium text-ink">{x.where}</p>
            <p className="whitespace-pre-line text-ink-2">{x.text}</p>
          </li>
        ))}
      </ul>
      <p className="text-sm text-ink-3">{t.leftOutHint}</p>
    </section>
  );
}

/** Each change as the line it was and the line it is now, so nothing changes unseen. */
function Changes({ changes }: { changes: TailorChange[] }) {
  if (changes.length === 0) return <p className="text-sm text-ink-2">{t.noChanges}</p>;
  return (
    <section className="flex flex-col gap-2" aria-labelledby="tailor-changes">
      <h3 id="tailor-changes" className="text-sm font-medium text-ink-2">
        {t.changesTitle}
      </h3>
      <ul className="flex flex-col divide-y divide-line rounded-sm border border-line">
        {changes.map((c, i) => (
          <li key={`${c.kind}-${i}`} className="flex flex-col gap-1 px-3 py-2.5 text-sm">
            <p className="font-medium text-ink">
              {t.kinds[c.kind]}
              {c.where && c.where.toLowerCase() !== t.kinds[c.kind].toLowerCase() && (
                <span className="font-normal text-ink-3">{` · ${c.where}`}</span>
              )}
            </p>
            {c.before && (
              <p className="text-ink-3">
                <span className="sr-only">{`${t.before}: `}</span>
                <del className="decoration-ink-3/60">{c.before}</del>
              </p>
            )}
            <p className="text-ink-2">
              <span className="sr-only">{`${t.after}: `}</span>
              <ins className="no-underline">{c.after}</ins>
            </p>
          </li>
        ))}
      </ul>
    </section>
  );
}

/** The kept PDF of a version, if this browser still has it. */
function useVersionFile(v: { id: string; active: boolean } | undefined): OriginalFile | null {
  const [file, setFile] = useState<OriginalFile | null>(null);
  const id = v?.id;
  const active = v?.active ?? false;
  useEffect(() => {
    if (!id) return;
    let live = true;
    const load = () => void loadOriginalOf(id, active).then((f) => live && setFile(f));
    load();
    const off = onOriginalChange(load);
    return () => {
      live = false;
      off();
    };
  }, [id, active]);
  return id ? file : null;
}
