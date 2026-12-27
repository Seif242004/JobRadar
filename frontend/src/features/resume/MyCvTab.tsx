import { useMemo, useState } from 'react';
import { createPortal } from 'react-dom';
import type { Profile } from '@/api/profile';
import { tailoringApi } from '@/api/tailoring';
import { PdfButton } from '@/components/domain/PdfButton';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { resume as resumeText } from '@/i18n/resume';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { useMediaQuery } from '@/lib/useMediaQuery';
import { analyze } from './ats';
import { CvVersionsBar } from './CvVersionsBar';
import type { Resume } from './model';
import { useOriginal, type OriginalFile } from './originalFile';
import { OriginalPdf } from './OriginalPdf';
import { ResumeEditor } from './ResumeEditor';
import { cvFileName, toRenderRequest } from './renderPdf';
import { ResumePreview } from './ResumePreview';
import { StartCv } from './StartCv';
import { useResume } from './storage';
import { useSaveToBank } from './useSaveToBank';

const t = resumeText;

/** CV studio's main tab: the row of CV versions, then the active one as a form next to its page. */
export function MyCvTab(props: { profile?: Profile | undefined; onCheck: () => void }) {
  return (
    <div className="flex flex-col gap-5">
      <CvVersionsBar />
      <ActiveCv {...props} />
    </div>
  );
}

/** The CV being edited: the uploaded file, or the form next to the page it makes. */
function ActiveCv({ profile, onCheck }: { profile?: Profile | undefined; onCheck: () => void }) {
  const toast = useToast();
  const [resume, setResume] = useResume();
  const [starting, setStarting] = useState(false);
  const [view, setView] = useState<'edit' | 'preview'>('edit');
  const [fileView, setFileView] = useState<'file' | 'read'>('file');
  const wide = useMediaQuery('(min-width: 64rem)');
  const bank = useSaveToBank(resume, profile);
  const original = useOriginal();
  const originalBlob = useMemo(
    () => (original ? new Blob([original.bytes], { type: original.type || 'application/pdf' }) : null),
    [original],
  );
  // The layout and writing part of the ATS check needs no job, so it can sit on the button itself.
  const formatScore = useMemo(() => (resume ? analyze(resume, '').score : null), [resume]);
  const checkLabel = formatScore === null ? t.checkAts : fmt(t.checkAtsScore, { n: formatScore });

  const save = (next: Resume) => {
    if (!setResume(next)) toast.show(t.saveFailed, 'error', { durationMs: 10000 });
  };
  const start = (next: Resume) => {
    const previous = resume;
    save(next);
    setStarting(false);
    setView('edit');
    if (previous) {
      toast.show(t.replaced, 'info', { action: { label: en.app.undo, onClick: () => save(previous) } });
    }
  };

  if (!resume || starting) {
    return (
      <div className="flex flex-col gap-4">
        <StartCv profile={profile} onStart={start} />
        {resume && (
          <div>
            <Button variant="ghost" onClick={() => setStarting(false)}>
              {en.app.cancel}
            </Button>
          </div>
        )}
      </div>
    );
  }

  const bankButton = profile && (
    <Button
      size="sm"
      icon="radar"
      loading={bank.save.isPending}
      disabled={bank.blocked || bank.pending === 0}
      title={bank.blocked ? t.bank.template : t.bank.hint}
      onClick={() => bank.save.mutate()}
    >
      {bank.pending === 0 ? t.bank.upToDate : fmt(t.bank.actionCount, { n: bank.pending })}
    </Button>
  );

  if (resume.origin === 'pdf') {
    const editCopy = () => {
      save({ ...resume, origin: 'editor' });
      setView('edit');
      toast.show(t.original.editing, 'info', {
        action: { label: en.app.undo, onClick: () => save({ ...resume, origin: 'pdf' }) },
      });
    };
    return (
      <div className="flex flex-col gap-4">
        <div className="flex items-center justify-between gap-3">
          <p className="flex items-center gap-1.5 text-sm text-ink-3" title={t.savedLocallyHint}>
            <Icon name="check" size={16} className="text-success" />
            {t.savedLocally}
          </p>
          <Button variant="ghost" size="sm" onClick={() => setStarting(true)}>
            {t.replace}
          </Button>
        </div>
        <p className="text-ink-2">{t.original.lede}</p>
        <div className="flex flex-wrap items-center gap-2">
          {original && (
            <PdfButton
              size="sm"
              variant="primary"
              icon="file"
              filename={original.name || 'CV.pdf'}
              blob={originalBlob}
            >
              {t.original.download}
            </PdfButton>
          )}
          <Button size="sm" icon="search" onClick={onCheck}>
            {checkLabel}
          </Button>
          {bankButton}
          <Button size="sm" variant="ghost" icon="pen" title={t.original.editHint} onClick={editCopy}>
            {t.original.edit}
          </Button>
        </div>
        {!wide && (
          <Segmented
            label={t.viewLabel}
            value={fileView}
            options={[
              ['file', t.original.tabs.file],
              ['read', t.original.tabs.read],
            ]}
            onChange={setFileView}
          />
        )}
        <div className="grid grid-cols-[minmax(0,1fr)] gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)] lg:items-start">
          {(wide || fileView === 'file') && <FileView original={original} resume={resume} />}
          {(wide || fileView === 'read') && <ReadView resume={resume} />}
        </div>
      </div>
    );
  }

  const showEditor = wide || view === 'edit';
  const showPreview = wide || view === 'preview';

  return (
    <div className="flex flex-col gap-4">
      <div className="flex items-center justify-between gap-3">
        <p className="flex items-center gap-1.5 text-sm text-ink-3" title={t.savedLocallyHint}>
          <Icon name="check" size={16} className="text-success" />
          {t.savedLocally}
        </p>
        <Button variant="ghost" size="sm" onClick={() => setStarting(true)}>
          {t.replace}
        </Button>
      </div>
      <div className="flex flex-wrap items-center gap-2">
        <PdfButton
          size="sm"
          variant="primary"
          icon="file"
          filename={cvFileName(resume.name, 'CV')}
          load={() => tailoringApi.renderPdf(toRenderRequest(resume, cvFileName(resume.name, 'CV')))}
          onFailed={() => window.print()}
        >
          {t.download}
        </PdfButton>
        <Button size="sm" icon="search" onClick={onCheck}>
          {checkLabel}
        </Button>
        {bankButton}
      </div>

      {profile && bank.blocked && <p className="text-sm text-ink-3">{t.bank.template}</p>}

      {!wide && (
        <Segmented
          label={t.viewLabel}
          value={view}
          options={[
            ['edit', t.view.edit],
            ['preview', t.view.preview],
          ]}
          onChange={setView}
        />
      )}

      <div className="grid grid-cols-[minmax(0,1fr)] gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)] lg:items-start">
        {showEditor && <ResumeEditor resume={resume} onChange={save} />}
        {showPreview && (
          <div className="lg:sticky lg:top-20">
            <ResumePreview resume={resume} className="mx-auto max-w-[816px] rounded-sm border border-line" />
          </div>
        )}
      </div>
      {createPortal(
        <div className="resume-print-root" aria-hidden="true">
          <ResumePreview resume={resume} />
        </div>,
        document.body,
      )}
    </div>
  );
}

/**
 * The two-way switch shown above the CV on a phone. It sticks under the app's header, so it stays
 * in reach while the page scrolls.
 */
function Segmented<V extends string>({
  label,
  value,
  options,
  onChange,
}: {
  label: string;
  value: V;
  options: [V, string][];
  onChange: (v: V) => void;
}) {
  return (
    // The outer strip is the page colour, so nothing scrolls into view between the header and the switch.
    <div className="sticky top-[var(--chrome-h,3.5rem)] z-20 -my-2 bg-canvas py-2">
      <div
        role="group"
        aria-label={label}
        className="grid grid-cols-2 rounded-sm border border-line-strong bg-surface p-0.5"
      >
        {options.map(([v, text]) => (
          <button
            key={v}
            type="button"
            aria-pressed={value === v}
            onClick={() => onChange(v)}
            className={cn(
              'h-9 rounded-xs text-sm font-medium transition-colors duration-[var(--duration-fast)]',
              value === v ? 'bg-raised text-ink' : 'text-ink-2 hover:text-ink',
            )}
          >
            {text}
          </button>
        ))}
      </div>
    </div>
  );
}

/** The uploaded file, or what was read from it when this browser no longer has the file. */
function FileView({ original, resume }: { original: OriginalFile | null | undefined; resume: Resume }) {
  if (original === undefined)
    return <div className="aspect-[8.5/11] animate-pulse rounded-sm border border-line bg-raised" />;
  if (!original)
    return (
      <div className="flex flex-col gap-3">
        <p className="text-sm text-ink-3">{t.original.missing}</p>
        <ResumePreview
          resume={resume}
          className="mx-auto w-full max-w-[816px] rounded-sm border border-line"
        />
      </div>
    );
  return <OriginalPdf file={original} />;
}

/** What JobRadar took from the file, laid out as a page, with a count to check at a glance. */
function ReadView({ resume }: { resume: Resume }) {
  return (
    <section className="flex flex-col gap-3 lg:sticky lg:top-20" aria-labelledby="cv-read">
      <div>
        <h2 id="cv-read" className="font-semibold">
          {t.original.readTitle}
        </h2>
        <p className="text-sm text-ink-3">
          {fmt(t.original.counts, {
            exp: resume.experience.length,
            prj: resume.projects.length,
            edu: resume.education.length,
            skl: resume.skills.length,
            lnk: resume.links.length,
          })}
          . {t.original.readLede}
        </p>
      </div>
      <ResumePreview resume={resume} className="mx-auto w-full max-w-[816px] rounded-sm border border-line" />
    </section>
  );
}
