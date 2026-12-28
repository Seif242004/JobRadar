import { review } from './coach/review';
import type { Resume } from './model';
import { useFieldWords } from '@/features/onboarding/useFieldWords';
import { useDeferredValue, useMemo, useState, type SyntheticEvent } from 'react';
import { Button } from '@/components/ui/Button';
import { OverflowMenu, type MenuItem } from '@/components/ui/Craft';
import { Dialog } from '@/components/ui/Dialog';
import { ChoiceGroup, Field, Input } from '@/components/ui/Field';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { resume as resumeText } from '@/i18n/resume';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import {
  addVersion,
  removeVersion,
  renameVersion,
  setVersionKind,
  switchVersion,
  useCvLibrary,
  versionName,
  type CvKind,
  type CvVersionEntry,
} from './library';

const t = resumeText.library;

/**
 * The row of CVs above CV studio: one tab per version (AI, Backend, Main…), the active one being
 * the CV edited below. Adding a CV makes it active, so the screen below asks for its file.
 */
export function CvVersionsBar() {
  const words = useFieldWords();
  const toast = useToast();
  const versions = useCvLibrary();
  const [dialog, setDialog] = useState<{ mode: 'add' } | { mode: 'rename'; id: string } | null>(null);
  const active = versions.find((v) => v.active);
  const nameOf = (v: CvVersionEntry) => versionName(v, versions.indexOf(v), t.first);

  const pick = async (id: string) => {
    if (!(await switchVersion(id))) toast.show(t.switchFailed, 'error', { durationMs: 10000 });
  };

  const menu: MenuItem[] = active
    ? [
        {
          id: 'rename',
          label: t.rename,
          icon: 'pen',
          onSelect: () => setDialog({ mode: 'rename', id: active.id }),
        },
        active.kind === 'main'
          ? { id: 'kind', label: t.makePage, icon: 'file', onSelect: () => setVersionKind(active.id, 'page') }
          : {
              id: 'kind',
              label: t.makeMain,
              icon: 'bookmark',
              onSelect: () => setVersionKind(active.id, 'main'),
            },
        {
          id: 'remove',
          label: t.remove,
          icon: 'trash',
          tone: 'danger',
          onSelect: () => {
            const name = nameOf(active);
            void removeVersion(active.id).then((removed) => {
              if (!removed) return;
              toast.show(fmt(t.removed, { name }), 'info', {
                durationMs: 10_000,
                action: { label: en.app.undo, onClick: () => void removed.undo() },
                onGone: () => void removed.forget(),
              });
            });
          },
        },
      ]
    : [];

  return (
    <section aria-labelledby="cv-library" className="flex flex-col gap-2">
      <div className="flex items-baseline justify-between gap-3">
        <h2 id="cv-library" className="text-sm font-semibold">
          {t.label}
        </h2>
        {active && (
          <OverflowMenu label={fmt(t.more, { name: nameOf(active) })} items={menu}>
            <span className="sr-only">{fmt(t.more, { name: nameOf(active) })}</span>
            <span aria-hidden className="text-lg leading-none">
              ⋯
            </span>
          </OverflowMenu>
        )}
      </div>
      <div role="group" aria-label={t.label} className="flex gap-2 overflow-x-auto pb-1">
        {versions.map((v) => (
          <button
            key={v.id}
            type="button"
            aria-pressed={v.active}
            onClick={() => void pick(v.id)}
            className={cn(
              'flex min-h-11 shrink-0 flex-col items-start justify-center rounded-sm border px-3 py-1.5 text-left transition-colors duration-[var(--duration-fast)] sm:min-h-10',
              v.active
                ? 'border-accent bg-accent-soft text-ink'
                : 'border-line-strong text-ink-2 hover:border-ink-3 hover:text-ink',
            )}
          >
            <span className="text-sm font-medium">{nameOf(v)}</span>
            <span className="text-xs text-ink-3">
              {v.kind === 'main' ? t.mainBadge : v.resume ? <PageBadge resume={v.resume} /> : t.empty}
            </span>
          </button>
        ))}
        <Button
          size="sm"
          variant="ghost"
          icon="plus"
          className="shrink-0 self-center"
          onClick={() => setDialog({ mode: 'add' })}
        >
          {t.add}
        </Button>
      </div>
      {active?.kind === 'main' ? (
        <p className="text-sm text-ink-3">{t.mainNote}</p>
      ) : (
        versions.length === 1 && <p className="text-sm text-ink-3 max-md:hidden">{words.cvLede}</p>
      )}
      {dialog && (
        <VersionDialog
          mode={dialog.mode}
          initialName={dialog.mode === 'rename' ? (versions.find((v) => v.id === dialog.id)?.name ?? '') : ''}
          hasMain={versions.some((v) => v.kind === 'main')}
          onClose={() => setDialog(null)}
          onSave={async (name, kind) => {
            if (dialog.mode === 'rename') renameVersion(dialog.id, name);
            else if (!(await addVersion(name, kind)))
              toast.show(t.switchFailed, 'error', { durationMs: 10000 });
            setDialog(null);
          }}
        />
      )}
    </section>
  );
}

/** What a one-page CV scores, so the weak one is easy to spot. */
function PageBadge({ resume }: { resume: Resume }) {
  const current = useDeferredValue(resume);
  const score = useMemo(() => review(current).score, [current]);
  return fmt(t.pageBadge, { score });
}

function VersionDialog({
  mode,
  initialName,
  hasMain,
  onClose,
  onSave,
}: {
  mode: 'add' | 'rename';
  initialName: string;
  hasMain: boolean;
  onClose: () => void;
  onSave: (name: string, kind: CvKind) => Promise<void>;
}) {
  const words = useFieldWords();
  const [name, setName] = useState(initialName);
  // The first extra CV is most often the long Main one; after that, more one-page CVs.
  const [kind, setKind] = useState<CvKind>(hasMain ? 'page' : 'main');
  const [busy, setBusy] = useState(false);
  const submit = async (e: SyntheticEvent) => {
    e.preventDefault();
    setBusy(true);
    await onSave(name, kind);
  };
  return (
    <Dialog open onClose={onClose} title={mode === 'add' ? t.addTitle : t.rename}>
      <form className="flex flex-col gap-4" onSubmit={(e) => void submit(e)}>
        <Field label={t.nameLabel} hint={words.cvNameHint}>
          <Input value={name} data-autofocus maxLength={40} onChange={(e) => setName(e.target.value)} />
        </Field>
        {mode === 'add' && (
          <ChoiceGroup<CvKind>
            label={t.kindLabel}
            options={['page', 'main']}
            value={kind}
            onChange={setKind}
            labelOf={(k) => (k === 'main' ? t.kindMain : t.kindPage)}
          />
        )}
        <div className="flex justify-end gap-2">
          <Button type="button" variant="ghost" onClick={onClose}>
            {en.app.cancel}
          </Button>
          <Button type="submit" variant="primary" loading={busy}>
            {mode === 'add' ? t.create : t.rename}
          </Button>
        </div>
      </form>
    </Dialog>
  );
}
