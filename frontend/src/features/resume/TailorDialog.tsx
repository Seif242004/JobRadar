import { useQuery } from '@tanstack/react-query';
import { useEffect, useMemo, useState } from 'react';
import { createPortal } from 'react-dom';
import { Link } from 'react-router';
import { ingestionApi } from '@/api/ingestion';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { Dialog } from '@/components/ui/Dialog';
import { Select } from '@/components/ui/Field';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { useCvLibrary, versionName, type CvVersionEntry } from './library';
import { downloadOriginal, loadOriginalOf, onOriginalChange, type OriginalFile } from './originalFile';
import { OriginalPdf } from './OriginalPdf';
import { ResumePreview } from './ResumePreview';
import { asWritten, rankVersions, tailorResume, type JobForTailoring, type TailorChange } from './tailor';

const t = en.resume.tailor;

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
  const tailored = useMemo(
    () => (base?.resume && job ? tailorResume(base.resume, main, job) : null),
    [base, main, job],
  );
  const [view, setView] = useState<'tailored' | 'original'>('tailored');
  const original = useVersionFile(base);
  const nameOf = (v: CvVersionEntry) => versionName(v, versions.indexOf(v), en.resume.library.first);

  // Printing names the PDF after the page title, so it reads "Name - Company" in the save dialog.
  const print = () => {
    const previous = document.title;
    document.title = [tailored?.resume.name, p?.companyName].filter(Boolean).join(' - ') || previous;
    const restore = () => {
      document.title = previous;
      window.removeEventListener('afterprint', restore);
    };
    window.addEventListener('afterprint', restore);
    window.print();
  };
  const useOriginal = () => {
    if (original) downloadOriginal(original);
    else {
      setView('original');
      print();
    }
  };

  const open = postingId !== null;
  return (
    <Dialog
      open={open}
      onClose={onClose}
      title={t.title}
      wide
      footer={
        tailored && (
          <>
            <Button variant="ghost" icon="file" title={t.useOriginalHint} onClick={useOriginal}>
              {t.useOriginal}
            </Button>
            <Button variant="primary" icon="download" onClick={print}>
              {t.download}
            </Button>
          </>
        )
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
              {fmt(t.coverageChange, { before: tailored.coverageBefore, after: tailored.coverageAfter })}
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

          <Changes changes={tailored.changes} />

          {tailored.missing.length > 0 && (
            <section className="flex flex-col gap-1.5" aria-labelledby="tailor-missing">
              <h3 id="tailor-missing" className="text-sm font-medium text-ink-2">
                {t.missingTitle}
              </h3>
              <p className="text-sm text-ink">
                {tailored.missing
                  .slice(0, 10)
                  .map((k) => asWritten(k, job?.text ?? ''))
                  .join(', ')}
              </p>
              <p className="text-sm text-ink-3">{t.missingHint}</p>
            </section>
          )}

          <details className="text-sm text-ink-3">
            <summary className="cursor-pointer font-medium text-ink-2">{t.howTitle}</summary>
            <p className="mt-1.5 max-w-prose">{t.how}</p>
          </details>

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
                  view === v ? 'bg-raised text-ink' : 'text-ink-2 hover:text-ink',
                )}
              >
                {t.view[v]}
              </button>
            ))}
          </div>
          {view === 'original' && original ? (
            <OriginalPdf file={original} />
          ) : (
            <ResumePreview
              resume={view === 'tailored' ? tailored.resume : base.resume}
              className="mx-auto w-full max-w-[816px] rounded-sm border border-line"
            />
          )}
        </div>
      )}
      {open &&
        tailored &&
        createPortal(
          <div className="resume-print-root" aria-hidden="true">
            <ResumePreview resume={view === 'original' && base ? base.resume : tailored.resume} />
          </div>,
          document.body,
        )}
    </Dialog>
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
