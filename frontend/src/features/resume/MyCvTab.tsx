import { useState } from 'react';
import { createPortal } from 'react-dom';
import type { Profile } from '@/api/profile';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { useMediaQuery } from '@/lib/useMediaQuery';
import type { Resume } from './model';
import { ResumeEditor } from './ResumeEditor';
import { ResumePreview } from './ResumePreview';
import { StartCv } from './StartCv';
import { useResume } from './storage';
import { useSaveToBank } from './useSaveToBank';

const t = en.resume;

/** CV studio's main tab: the CV as a form next to the page it makes. */
export function MyCvTab({ profile, onCheck }: { profile?: Profile | undefined; onCheck: () => void }) {
  const toast = useToast();
  const [resume, setResume] = useResume();
  const [starting, setStarting] = useState(false);
  const [view, setView] = useState<'edit' | 'preview'>('edit');
  const wide = useMediaQuery('(min-width: 64rem)');
  const bank = useSaveToBank(resume, profile);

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

  const showEditor = wide || view === 'edit';
  const showPreview = wide || view === 'preview';

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="flex items-center gap-1.5 text-sm text-ink-3" title={t.savedLocallyHint}>
          <Icon name="check" size={16} className="text-accent" />
          {t.savedLocally}
        </p>
        <div className="flex flex-wrap items-center gap-2">
          <Button variant="ghost" size="sm" onClick={() => setStarting(true)}>
            {t.replace}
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
              {bank.pending === 0 ? t.bank.upToDate : fmt(t.bank.actionCount, { n: bank.pending })}
            </Button>
          )}
          <Button size="sm" icon="search" onClick={onCheck}>
            {t.checkAts}
          </Button>
          <Button
            size="sm"
            variant="primary"
            icon="file"
            title={t.downloadHint}
            onClick={() => window.print()}
          >
            {t.download}
          </Button>
        </div>
      </div>

      {profile && bank.blocked && <p className="text-sm text-ink-3">{t.bank.template}</p>}

      {!wide && (
        <div
          role="group"
          aria-label={t.viewLabel}
          className="grid grid-cols-2 rounded-sm border border-line-strong p-0.5"
        >
          {(['edit', 'preview'] as const).map((v) => (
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
      )}

      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)] lg:items-start">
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
