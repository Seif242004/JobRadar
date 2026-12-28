import { lazy, Suspense, useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router';
import type { Profile } from '@/api/profile';
import { PdfButton } from '@/components/domain/PdfButton';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { OverflowMenu, type MenuItem } from '@/components/ui/Craft';
import { Panel } from '@/components/ui/Page';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { formFill as formText } from '@/i18n/formFill';
import { systemReads as readsText } from '@/i18n/systemReads';
import { linkedIn as linkedInText } from '@/i18n/linkedIn';
import { resume as resumeText } from '@/i18n/resume';
import { review as reviewText } from '@/i18n/review';
import { cn } from '@/lib/cn';
import { deliverFile } from '@/lib/files/deliver';
import { useMediaQuery } from '@/lib/useMediaQuery';
import { Coach } from './coach/Coach';
import { CvVersionsBar } from './CvVersionsBar';
import { useCvLibrary } from './library';
import { contentOf, DESIGNS, resumeToText, withRead, type Resume } from './model';
import { useOriginal, type OriginalFile } from './originalFile';
import { PdfPages } from './PdfPages';
import { useCvPage } from './page/useCvPage';
import { cvBaseName, cvFileName } from './fileName';
import { WORD_TYPE, wordOf } from './word/writeWord';
import { ResumeEditor } from './ResumeEditor';
import { StartCv } from './StartCv';
import { loadResume, saveResume, useResume } from './storage';
import { useSaveToBank } from './useSaveToBank';

const t = resumeText;
const SystemReadsDialog = lazy(() =>
  import('@/features/systemReads/SystemReadsDialog').then((m) => ({ default: m.SystemReadsDialog })),
);
const FormFillDialog = lazy(() =>
  import('@/features/formFill/FormFillDialog').then((m) => ({ default: m.FormFillDialog })),
);
const LinkedInDialog = lazy(() =>
  import('@/features/linkedIn/LinkedInDialog').then((m) => ({ default: m.LinkedInDialog })),
);
const c = reviewText.coach;
const p = reviewText.page;

type View = 'fixes' | 'edit' | 'page';

/** CV studio's main tab: the row of CV versions, then the active one with its score, fixes and page. */
export function MyCvTab({ profile, onCheck }: { profile?: Profile | undefined; onCheck: () => void }) {
  const toast = useToast();
  const [resume, setResume] = useResume();
  const [params, setParams] = useSearchParams();
  const [starting, setStarting] = useState(params.get('add') === '1');
  const [view, setView] = useState<View>('fixes');
  const wide = useMediaQuery('(min-width: 64rem)');
  const bank = useSaveToBank(resume, profile);
  const original = useOriginal();
  const versions = useCvLibrary();
  const active = versions.find((v) => v.active);
  useLayoutOf(resume, original);
  // Kept here, so the page is ready when a phone switches to it, and a tap can open the share sheet.
  const drawn = useCvPage(resume, original);
  const [reads, setReads] = useState(false);
  const showReads = () => setReads(true);

  const save = (next: Resume) => {
    if (!setResume(withRead(next, resume))) toast.show(t.saveFailed, 'error', { durationMs: 10000 });
  };
  // A reload after this must open the CV, not the way in again.
  const stopStarting = () => {
    setStarting(false);
    if (params.has('add')) setParams({}, { replace: true, preventScrollReset: true });
  };
  const start = (next: Resume, how: 'pdf' | 'text' | 'sample' | 'profile' | 'blank') => {
    const previous = resume;
    setResume(next);
    stopStarting();
    // A file is read and rated; a page to fill in starts with the form.
    setView(how === 'pdf' || how === 'text' ? 'fixes' : 'edit');
    if (previous) {
      toast.show(t.replaced, 'info', { action: { label: en.app.undo, onClick: () => setResume(previous) } });
    }
  };

  if (!resume || starting) {
    return (
      <div className="flex flex-col gap-4">
        {/* Someone adding their first CV has none to pick from, and on a phone the row hid the upload. */}
        {!starting && versions.length > 1 && <CvVersionsBar />}
        <StartCv profile={profile} onStart={start} quiet={Boolean(resume)} />
        {resume && (
          <div>
            <Button variant="ghost" onClick={stopStarting}>
              {en.app.cancel}
            </Button>
          </div>
        )}
      </div>
    );
  }

  const tab = wide && view === 'page' ? 'fixes' : view;
  const tabs: [View, string][] = [
    ['fixes', c.tabs.fixes],
    ['edit', c.tabs.edit],
    ...(wide ? [] : ([['page', c.tabs.page]] as [View, string][])),
  ];

  // On a phone the score comes first, and what can be done with the whole CV follows it.
  const tools = (
    <>
      <div className="flex flex-wrap items-center gap-2">
        <Button size="sm" icon="search" onClick={onCheck}>
          {t.checkAts}
        </Button>
        {profile && (
          <Button
            size="sm"
            icon="radar"
            loading={bank.save.isPending}
            disabled={bank.blocked || bank.pending === 0}
            title={bank.blocked ? t.bank.template : t.bank.hint}
            onClick={() => bank.save.mutate()}
          >
            {bank.pending === 0
              ? t.bank.upToDate
              : fmt(bank.pending === 1 ? t.bank.actionOne : t.bank.actionCount, { n: bank.pending })}
          </Button>
        )}
        <Button variant="ghost" size="sm" onClick={() => setStarting(true)}>
          {t.replace}
        </Button>
        <span className="ml-auto flex items-center gap-1.5 text-sm text-ink-3" title={t.savedLocallyHint}>
          <Icon name="check" size={16} className="text-success" />
          {t.savedLocally}
        </span>
      </div>
      {profile && bank.blocked && <p className="text-sm text-ink-3">{t.bank.template}</p>}
    </>
  );

  return (
    <div className="flex flex-col gap-4">
      <CvVersionsBar />
      {reads && drawn.page && (
        <Suspense fallback={null}>
          <SystemReadsDialog resume={resume} bytes={drawn.page.bytes} onClose={() => setReads(false)} />
        </Suspense>
      )}
      {wide && tools}

      <div className="grid grid-cols-[minmax(0,1fr)] gap-6 lg:grid-cols-[minmax(0,5fr)_minmax(0,6fr)] lg:items-start">
        <div className="flex min-w-0 flex-col gap-4">
          <Segmented label={c.view} value={tab} options={tabs} onChange={setView} />
          {tab === 'fixes' && (
            <Coach
              resume={resume}
              onChange={save}
              onEdit={() => setView('edit')}
              onSystemReads={drawn.page ? showReads : undefined}
              aiAllowed={active?.kind !== 'main'}
            />
          )}
          {tab === 'edit' && <ResumeEditor resume={resume} onChange={save} />}
          {tab === 'page' && (
            <PagePane
              resume={resume}
              original={original}
              drawn={drawn}
              onChange={save}
              onSystemReads={showReads}
            />
          )}
        </div>
        {wide && (
          <div className="min-w-0 lg:sticky lg:top-20">
            <PagePane
              resume={resume}
              original={original}
              drawn={drawn}
              onChange={save}
              onSystemReads={showReads}
            />
          </div>
        )}
      </div>
      {!wide && tools}
    </div>
  );
}

/** Finds out once how the uploaded file is laid out: columns, a photo, tiny type. It is part of the score. */
function useLayoutOf(resume: Resume | null, original: OriginalFile | null | undefined) {
  const wanted = resume?.origin === 'pdf' && !resume.layout && original ? original.bytes : null;
  useEffect(() => {
    if (!wanted) return;
    let live = true;
    void import('./page/makePage')
      .then(async ({ readFile, layoutOf }) => layoutOf(await readFile(wanted)))
      .then(
        (layout) => {
          const now = loadResume();
          if (live && now && !now.layout) saveResume(withRead({ ...now, layout }, now));
        },
        () => undefined,
      );
    return () => {
      live = false;
    };
  }, [wanted]);
}

/** The CV as a page: the file itself, or the file with the changes set into it. This is what downloads. */
function PagePane({
  resume,
  original,
  drawn: { page, busy, failed },
  onChange,
  onSystemReads,
}: {
  resume: Resume;
  original: OriginalFile | null | undefined;
  drawn: ReturnType<typeof useCvPage>;
  onChange: (next: Resume) => void;
  onSystemReads: () => void;
}) {
  const toast = useToast();
  const [showFile, setShowFile] = useState(false);
  const changed = Boolean(page && !page.untouched);
  const fromFile = resume.origin === 'pdf' && Boolean(original);
  const comparing = showFile && changed && original;
  const blob = useMemo(() => (page ? new Blob([page.bytes], { type: 'application/pdf' }) : null), [page]);
  const read = resume.read;
  const [linkedIn, setLinkedIn] = useState(false);
  const [filling, setFilling] = useState(false);
  const others: MenuItem[] = [
    {
      id: 'word',
      label: p.word,
      icon: 'download',
      onSelect: () => {
        const name = `${cvBaseName(resume.name, 'CV')}.docx`;
        void import('./word/fitWord')
          .then(({ fitWord }) => fitWord(resume))
          // Without the fonts to measure with, the file is made all the same, at its usual size.
          .then(
            ({ bytes }) => bytes,
            () => wordOf(resume),
          )
          .then((bytes) => deliverFile(new Blob([bytes], { type: WORD_TYPE }), name))
          .then((how) => {
            if (how === 'saved') toast.show(p.wordNote, 'success');
            else if (how === 'needs-tap') toast.show(resumeText.tailor.again);
          });
      },
    },
    {
      id: 'copy',
      label: p.copy,
      icon: 'copy',
      onSelect: () => {
        void navigator.clipboard.writeText(resumeToText(resume)).then(
          () => toast.show(p.copied, 'success'),
          () => toast.show(p.copyFailed, 'error'),
        );
      },
    },
    ...(page
      ? [{ id: 'reads', label: readsText.menu, icon: 'search' as const, onSelect: onSystemReads }]
      : []),
    { id: 'form', label: formText.menu, icon: 'list', onSelect: () => setFilling(true) },
    { id: 'linkedin', label: linkedInText.menu, icon: 'share', onSelect: () => setLinkedIn(true) },
  ];
  const notes = page
    ? [
        page.untouched
          ? p.file
          : page.clean
            ? resume.layout?.columns && resume.look === 'file' && fromFile
              ? p.columns
              : resume.layout?.untitled && resume.look === 'file' && fromFile
                ? p.untitled
                : p.clean
            : p.changed,
        !page.untouched && fromFile && resume.layout?.picture && p.picture,
        page.otherFonts.length > 0 && fmt(p.fonts, { fonts: page.otherFonts.join(', ') }),
      ].filter((x): x is string => Boolean(x))
    : [];

  return (
    <section className="flex flex-col gap-3" aria-label={p.label}>
      {linkedIn && (
        <Suspense fallback={null}>
          <LinkedInDialog resume={resume} onClose={() => setLinkedIn(false)} />
        </Suspense>
      )}
      {filling && (
        <Suspense fallback={null}>
          <FormFillDialog resume={resume} onClose={() => setFilling(false)} />
        </Suspense>
      )}
      <div className="flex flex-wrap items-center gap-2">
        <PdfButton
          size="sm"
          variant="primary"
          icon="file"
          filename={page?.untouched && original ? original.name : cvFileName(resume.name, 'CV')}
          blob={blob}
          disabled={!page || busy}
        >
          {p.download}
        </PdfButton>
        <OverflowMenu label={p.more} items={others}>
          <span className="sr-only">{p.more}</span>
          <span aria-hidden className="text-lg leading-none">
            ⋯
          </span>
        </OverflowMenu>
        {changed && fromFile && (
          <Button size="sm" aria-pressed={showFile} onClick={() => setShowFile((v) => !v)}>
            {showFile ? p.showFixed : p.showFile}
          </Button>
        )}
        {fromFile && !resume.layout?.columns && (
          <Button
            size="sm"
            variant="ghost"
            onClick={() => onChange({ ...resume, look: resume.look === 'clean' ? 'file' : 'clean' })}
          >
            {resume.look === 'clean' ? p.fileLook : p.cleanLook}
          </Button>
        )}
        {fromFile && read && contentOf(read) !== contentOf(resume) && (
          <Button
            size="sm"
            variant="ghost"
            onClick={() => {
              const before = resume;
              onChange({ ...read, read, layout: resume.layout, look: 'file', skipped: resume.skipped });
              toast.show(p.resetDone, 'info', {
                action: { label: en.app.undo, onClick: () => onChange(before) },
              });
            }}
          >
            {p.reset}
          </Button>
        )}
      </div>
      <p className="text-sm text-ink-3" role="status">
        {failed ? p.failed : busy && page ? p.updating : (comparing ? [p.file] : notes).join(' ')}
      </p>
      {page?.clean && !comparing && (
        <div role="group" aria-label={p.design} className="flex flex-wrap items-center gap-1.5">
          <span className="mr-1 text-sm text-ink-2">{p.design}</span>
          {DESIGNS.map((d) => (
            <Button
              key={d}
              size="sm"
              variant={(resume.design ?? 'standard') === d ? 'secondary' : 'ghost'}
              aria-pressed={(resume.design ?? 'standard') === d}
              onClick={() => onChange({ ...resume, design: d })}
            >
              {p.designs[d]}
            </Button>
          ))}
        </div>
      )}
      {page ? (
        <PdfPages bytes={comparing ? original.bytes : page.bytes} label={p.label} />
      ) : (
        !failed && <div className="aspect-[1/1.414] animate-pulse rounded-sm border border-line bg-raised" />
      )}
      {failed && !page && (
        <Panel className="p-4 text-sm text-ink-2">
          <p>{p.failed}</p>
        </Panel>
      )}
    </section>
  );
}

/** The switch above the CV. On a phone it sticks under the app's header, so it stays in reach. */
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
    <div className="sticky top-[var(--chrome-h,3.5rem)] z-20 -my-2 bg-canvas py-2 lg:static lg:my-0 lg:py-0">
      <div
        role="group"
        aria-label={label}
        className="flex rounded-sm border border-line-strong bg-surface p-0.5"
      >
        {options.map(([v, text]) => (
          <button
            key={v}
            type="button"
            aria-pressed={value === v}
            onClick={() => onChange(v)}
            className={cn(
              'h-9 flex-1 rounded-xs text-sm font-medium transition-colors duration-[var(--duration-fast)] pointer-coarse:h-11',
              value === v ? 'bg-line-strong text-ink' : 'text-ink-2 hover:text-ink',
            )}
          >
            {text}
          </button>
        ))}
      </div>
    </div>
  );
}
