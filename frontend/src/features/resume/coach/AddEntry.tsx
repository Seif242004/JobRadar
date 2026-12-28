import { useState, type ReactNode } from 'react';
import { Button } from '@/components/ui/Button';
import { ChoiceGroup, Field, Input, Textarea } from '@/components/ui/Field';
import { review as text } from '@/i18n/review';
import type { EntryDraft } from './newEntry';

const t = text.coach.entry;

/** A few questions about one thing the person did, which become an entry of the CV. */
export function AddEntry({
  start,
  onAdd,
  skip,
}: {
  start: EntryDraft;
  onAdd: (draft: EntryDraft) => void;
  skip: ReactNode;
}) {
  const [draft, setDraft] = useState(start);
  const set = (part: Partial<EntryDraft>) => setDraft((d) => ({ ...d, ...part }));
  const words = t[draft.kind];
  const input = (key: 'title' | 'place' | 'start' | 'end', label: string, placeholder: string) => (
    <Field label={label}>
      <Input value={draft[key]} placeholder={placeholder} onChange={(e) => set({ [key]: e.target.value })} />
    </Field>
  );
  return (
    <form
      className="flex flex-col gap-3"
      onSubmit={(e) => {
        e.preventDefault();
        if (draft.title.trim()) onAdd(draft);
      }}
    >
      {start.title && <p className="text-sm text-ink-2">{t.found}</p>}
      {start.kind !== 'education' && (
        <ChoiceGroup<'work' | 'project'>
          label={t.kind}
          options={['work', 'project']}
          value={draft.kind === 'project' ? 'project' : 'work'}
          onChange={(kind) => set({ kind })}
          labelOf={(k) => t[k].name}
        />
      )}
      {input('title', words.title, words.titleHint)}
      {input('place', words.place, words.placeHint)}
      <div className="grid grid-cols-2 gap-3">
        {input('start', text.dates.start, text.dates.startPlaceholder)}
        {input('end', text.dates.end, text.dates.endPlaceholder)}
      </div>
      {draft.kind !== 'education' && (
        <Field label={t.lines} hint={t.linesHint}>
          <Textarea
            rows={4}
            value={draft.lines}
            placeholder={t.linesPlaceholder}
            onChange={(e) => set({ lines: e.target.value })}
          />
        </Field>
      )}
      <p className="text-sm text-ink-3">{text.coach.honest}</p>
      <div className="flex flex-wrap gap-2">
        <Button type="submit" variant="primary" size="sm" icon="check" disabled={!draft.title.trim()}>
          {t.add}
        </Button>
        {skip}
      </div>
    </form>
  );
}
