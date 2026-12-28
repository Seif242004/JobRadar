import { useDeferredValue, useId, useMemo, useState } from 'react';
import { Disclosure } from '@/components/ui/Disclosure';
import { Button } from '@/components/ui/Button';
import { Field, Input, Textarea } from '@/components/ui/Field';
import { Icon } from '@/components/ui/Icon';
import { Panel } from '@/components/ui/Page';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { resume as resumeText } from '@/i18n/resume';
import { review as text } from '@/i18n/review';
import { systemReads as readsText } from '@/i18n/systemReads';
import { cn } from '@/lib/cn';
import type { Resume } from '../model';
import { AddEntry } from './AddEntry';
import { AiWordings } from './AiWordings';
import { bandOf, type Band } from './band';
import { apply, applySafe, isSafe, POINTS, review, type CheckId, type Finding } from './review';

const t = text.coach;
const FIRST = 6;

const TONE: Record<Band, string> = {
  top: 'text-success',
  strong: 'text-success',
  fair: 'text-warm',
  weak: 'text-hot',
};
const BAR: Record<Band, string> = {
  top: 'bg-success',
  strong: 'bg-success',
  fair: 'bg-warm',
  weak: 'bg-hot',
};

const points = (n: number) =>
  n >= 10 ? String(Math.round(n)) : String(Math.max(0.1, Math.round(n * 10) / 10));

/**
 * The heart of CV studio: the CV's score, every reason it is not 100, and a fix for each to use, change
 * or skip. The score follows each fix at once.
 */
export function Coach({
  resume,
  onChange,
  onEdit,
  onSystemReads,
  aiAllowed = false,
}: {
  resume: Resume;
  onChange: (next: Resume) => void;
  onEdit: () => void;
  /** Shows the page's text the way a system reads it; missing while there is no page. */
  onSystemReads?: (() => void) | undefined;
  /** False for the Main CV, which is never sent anywhere. */
  aiAllowed?: boolean;
}) {
  const toast = useToast();
  // A long CV is checked after the press is shown, so buttons never feel stuck.
  const current = useDeferredValue(resume);
  const result = useMemo(() => review(current), [current]);
  // What the file scored as it was uploaded.
  const { read, layout } = current;
  const atUpload = useMemo(() => (read ? review({ ...read, layout, read }).score : null), [read, layout]);
  const [open, setOpen] = useState<string | null>(null);
  const [all, setAll] = useState(false);
  const todo = result.findings.filter((f) => !f.skipped);
  const skipped = result.findings.filter((f) => f.skipped);
  const safe = todo.filter(isSafe).length;
  const band = bandOf(result.score);
  // The first one is open, so the page shows at once what a fix looks like.
  const opened = todo.some((f) => f.id === open) ? open : open === '' ? null : (todo[0]?.id ?? null);

  const change = (next: Resume, message?: string) => {
    if (next === resume) return;
    onChange(next);
    if (message)
      toast.show(message, 'success', { action: { label: en.app.undo, onClick: () => onChange(resume) } });
  };
  const fixSafe = () => {
    const { resume: next, fixed } = applySafe(resume);
    change(next, fmt(fixed === 1 ? t.fixedOne : t.fixed, { n: fixed, score: review(next).score }));
  };
  const accept = (f: Finding, value?: string) => {
    if (f.how.kind === 'edit') onEdit();
    else change(apply(resume, f, value));
    setOpen(null);
  };
  const skip = (f: Finding) => {
    onChange({ ...resume, skipped: [...resume.skipped, f.id] });
    setOpen(null);
  };

  return (
    <div className="flex flex-col gap-4">
      <Panel className="flex flex-col gap-4 p-4 md:p-5" aria-labelledby="cv-score">
        <div className="flex items-end justify-between gap-4">
          <div>
            <h2 id="cv-score" className="font-semibold">
              {t.title}
            </h2>
            <p className="text-sm text-ink-3">{t.lede}</p>
            {atUpload !== null && atUpload < result.score && (
              <p className="text-sm font-medium text-success">
                {fmt(t.since, { was: atUpload, more: result.score - atUpload })}
              </p>
            )}
          </div>
          <p className="shrink-0 text-right" role="status">
            <span className={cn('figure-nums text-5xl leading-none font-semibold', TONE[band])}>
              {result.score}
            </span>
            <span className="block text-sm text-ink-3">{t.outOf}</span>
          </p>
        </div>
        <div className="h-2 overflow-hidden rounded-full bg-raised" aria-hidden="true">
          <div
            className={cn('h-full rounded-full transition-[width] duration-500', BAR[band])}
            style={{ width: `${result.score}%` }}
          />
        </div>
        <div className="flex flex-wrap items-center justify-between gap-3">
          <p className={cn('text-sm font-medium', TONE[band])}>{t.bands[band]}</p>
          {safe > 0 && (
            <Button variant="primary" icon="check" title={t.fixSafeHint} onClick={fixSafe}>
              {fmt(safe === 1 ? t.fixSafeOne : t.fixSafe, { n: safe })}
            </Button>
          )}
        </div>
        {safe > 0 && <p className="-mt-2 text-sm text-ink-3">{t.fixSafeHint}</p>}
      </Panel>

      {todo.length === 0 ? (
        skipped.length === 0 && (
          <Panel className="flex items-start gap-3 p-4 md:p-5">
            <Icon name="check" size={20} className="mt-0.5 shrink-0 text-success" />
            <p>{t.perfect}</p>
          </Panel>
        )
      ) : (
        <Panel className="overflow-hidden" aria-labelledby="cv-todo">
          <h2 id="cv-todo" className="px-4 pt-4 pb-3 font-semibold md:px-5">
            {t.todo}
          </h2>
          <ul className="divide-y divide-line border-t border-line">
            {(all ? todo : todo.slice(0, FIRST)).map((f) => (
              <Row
                key={f.id}
                finding={f}
                resume={aiAllowed ? current : null}
                open={opened === f.id}
                onToggle={() => setOpen(opened === f.id ? '' : f.id)}
                onAccept={(value) => accept(f, value)}
                onSkip={() => skip(f)}
                onSystemReads={f.title === text.layout.columns.title ? onSystemReads : undefined}
              />
            ))}
          </ul>
          {!all && todo.length > FIRST && (
            <div className="border-t border-line p-2">
              <Button variant="ghost" className="w-full" onClick={() => setAll(true)}>
                {fmt(t.more, { n: todo.length - FIRST })}
              </Button>
            </div>
          )}
        </Panel>
      )}

      {skipped.length > 0 && (
        <Disclosure
          className="rounded-lg border border-line bg-surface"
          summaryClass="px-4 text-sm font-medium md:px-5"
          summary={fmt(t.skipped, { n: skipped.length })}
        >
          <p className="px-4 pb-2 text-sm text-ink-3 md:px-5">{t.skippedHint}</p>
          <ul className="divide-y divide-line border-t border-line">
            {skipped.map((f) => (
              <li key={f.id} className="flex items-center justify-between gap-3 px-4 py-2 md:px-5">
                <span className="min-w-0 text-sm">
                  <span className="block truncate">{f.title}</span>
                  <span className="block truncate text-ink-3">{f.place}</span>
                </span>
                <Button
                  size="sm"
                  variant="ghost"
                  onClick={() => onChange({ ...resume, skipped: resume.skipped.filter((id) => id !== f.id) })}
                >
                  {t.unskip}
                </Button>
              </li>
            ))}
          </ul>
        </Disclosure>
      )}

      <Checks left={result.left} />
    </div>
  );
}

/** Every check with what it has of its points, so a good score can be looked into as well. */
function Checks({ left }: { left: Record<CheckId, number> }) {
  return (
    <Disclosure
      className="rounded-lg border border-line bg-surface"
      summaryClass="px-4 text-sm font-medium md:px-5"
      summary={t.checks}
    >
      <ul className="grid gap-x-6 border-t border-line px-4 py-2 text-sm sm:grid-cols-2 md:px-5">
        {(Object.keys(POINTS) as CheckId[]).map((id) => {
          const full = POINTS[id] - left[id] < 0.05;
          return (
            <li key={id} className="flex items-center justify-between gap-3 py-1.5">
              <span className="flex min-w-0 items-center gap-2">
                <Icon
                  name={full ? 'check' : 'x'}
                  size={14}
                  className={cn('shrink-0', full ? 'text-success' : 'text-ink-3')}
                />
                {resumeText.ats.checks[id]}
              </span>
              <span className={cn('figure-nums shrink-0', full ? 'text-ink-3' : 'text-ink')}>
                {fmt(t.check, { left: Math.round(left[id] * 10) / 10, of: POINTS[id] })}
              </span>
            </li>
          );
        })}
      </ul>
    </Disclosure>
  );
}

function Row({
  finding: f,
  resume,
  open,
  onToggle,
  onAccept,
  onSkip,
  onSystemReads,
}: {
  finding: Finding;
  onSystemReads?: (() => void) | undefined;
  /** The CV, where a line of it may go to the AI when asked. */
  resume: Resume | null;
  open: boolean;
  onToggle: () => void;
  onAccept: (value?: string) => void;
  onSkip: () => void;
}) {
  const id = useId();
  return (
    <li>
      <button
        type="button"
        aria-expanded={open}
        aria-controls={id}
        onClick={onToggle}
        className="flex min-h-11 w-full items-center gap-3 px-4 py-3 text-left hover:bg-raised md:px-5"
      >
        <span
          className="figure-nums w-12 shrink-0 rounded-xs bg-accent-soft px-1.5 py-0.5 text-center text-sm font-semibold text-accent-strong"
          aria-label={fmt(t.pointsLabel, { n: points(f.cost) })}
        >
          {fmt(t.points, { n: points(f.cost) })}
        </span>
        <span className="min-w-0 flex-1">
          <span className="block font-medium">{f.title}</span>
          <span className="block truncate text-sm text-ink-3">{f.place}</span>
        </span>
        <Icon
          name="chevronDown"
          size={16}
          className={cn('shrink-0 text-ink-3 transition-transform', open && 'rotate-180')}
        />
      </button>
      {open && (
        <div id={id} className="flex flex-col gap-3 px-4 pb-4 md:px-5">
          {/* A missing job costs points in many places; one reason says it, and the form does the rest. */}
          {(f.how.kind === 'entry' ? f.reasons.slice(0, 1) : f.reasons).map((x) => (
            <p key={x.check} className="text-sm text-ink-2">
              {f.reasons.length > 1 && f.how.kind !== 'entry' && (
                <span className="font-medium text-ink">{x.title}. </span>
              )}
              {x.why}
            </p>
          ))}
          {onSystemReads && (
            <Button size="sm" icon="search" className="self-start" onClick={onSystemReads}>
              {readsText.see}
            </Button>
          )}
          <Fix finding={f} onAccept={onAccept} onSkip={onSkip} />
          {resume && <AiWordings resume={resume} finding={f} onAccept={onAccept} />}
        </div>
      )}
    </li>
  );
}

/** The fix itself: a wording to use or change, a number to fill in, a date to add. */
function Fix({
  finding: f,
  onAccept,
  onSkip,
}: {
  finding: Finding;
  onAccept: (value?: string) => void;
  onSkip: () => void;
}) {
  const { how } = f;
  const [editing, setEditing] = useState<string | null>(null);
  const [value, setValue] = useState(how.kind === 'write' ? (how.start ?? '') : '');
  const [pick, setPick] = useState(0);
  const [start, end] = f.before.includes(' – ') ? f.before.split(' – ') : ['', f.before];
  const [from, setFrom] = useState(start ?? '');
  const [to, setTo] = useState(end ?? '');
  const skip = (
    <Button variant="ghost" size="sm" onClick={onSkip}>
      {t.skip}
    </Button>
  );

  if (editing !== null)
    return (
      <form
        className="flex flex-col gap-3"
        onSubmit={(e) => {
          e.preventDefault();
          onAccept(editing);
        }}
      >
        <Field label={text.size.label}>
          <Textarea rows={3} value={editing} autoFocus onChange={(e) => setEditing(e.target.value)} />
        </Field>
        <div className="flex gap-2">
          <Button type="submit" variant="primary" size="sm" disabled={!editing.trim()}>
            {t.save}
          </Button>
          <Button variant="ghost" size="sm" onClick={() => setEditing(null)}>
            {t.cancel}
          </Button>
        </div>
      </form>
    );

  if (how.kind === 'swap')
    return (
      <>
        {f.before && <Quote label={t.now} value={f.before} />}
        <Quote label={t.better} value={how.after} good />
        <div className="flex flex-wrap gap-2">
          <Button variant="primary" size="sm" icon="check" onClick={() => onAccept()}>
            {t.accept}
          </Button>
          <Button size="sm" icon="pen" onClick={() => setEditing(how.after)}>
            {t.edit}
          </Button>
          {skip}
        </div>
      </>
    );

  if (how.kind === 'choose')
    return (
      <>
        <Quote label={t.now} value={f.before} />
        <fieldset className="flex flex-col gap-1.5">
          <legend className="mb-1.5 text-sm font-medium">{t.pick}</legend>
          {how.options.map((o, i) => (
            <label
              key={o}
              className={cn(
                'flex min-h-11 cursor-pointer items-start gap-2.5 rounded-sm border px-3 py-2.5 text-sm',
                pick === i ? 'border-accent bg-accent-soft' : 'border-line hover:bg-raised',
              )}
            >
              <input
                type="radio"
                name={f.id}
                checked={pick === i}
                onChange={() => setPick(i)}
                className="mt-0.5 accent-[var(--color-accent)]"
              />
              {o}
            </label>
          ))}
        </fieldset>
        <div className="flex flex-wrap gap-2">
          <Button variant="primary" size="sm" icon="check" onClick={() => onAccept(how.options[pick])}>
            {t.accept}
          </Button>
          <Button size="sm" icon="pen" onClick={() => setEditing(how.options[pick] ?? f.before)}>
            {t.edit}
          </Button>
          {skip}
        </div>
      </>
    );

  if (how.kind === 'number') {
    const option = how.options[pick] ?? how.options[0];
    const line = `${option?.before ?? f.before} ${value.trim() || '__'}${option?.after ?? ''}`.replace(
      / {2,}/g,
      ' ',
    );
    return (
      <form
        className="flex flex-col gap-3"
        onSubmit={(e) => {
          e.preventDefault();
          if (value.trim()) onAccept(line);
        }}
      >
        <div role="group" aria-label={text.number.title} className="flex flex-wrap gap-2">
          {how.options.map((o, i) => (
            <button
              key={o.label}
              type="button"
              aria-pressed={pick === i}
              onClick={() => setPick(i)}
              className={cn(
                'h-8 rounded-full border px-3 text-sm pointer-coarse:h-11',
                pick === i
                  ? 'border-accent bg-accent-soft text-ink'
                  : 'border-line-strong text-ink-2 hover:text-ink',
              )}
            >
              {o.label}
            </button>
          ))}
        </div>
        <Field label={text.number.value} className="max-w-40">
          <Input
            inputMode="decimal"
            value={value}
            maxLength={12}
            onChange={(e) => setValue(e.target.value)}
          />
        </Field>
        <Quote label={text.number.result} value={line} good />
        <p className="text-sm text-ink-3">{t.honest}</p>
        <div className="flex flex-wrap gap-2">
          <Button type="submit" variant="primary" size="sm" icon="check" disabled={!value.trim()}>
            {t.accept}
          </Button>
          <Button size="sm" icon="pen" onClick={() => setEditing(value.trim() ? line : f.before)}>
            {t.edit}
          </Button>
          {skip}
        </div>
      </form>
    );
  }

  if (how.kind === 'write')
    return (
      <form
        className="flex flex-col gap-3"
        onSubmit={(e) => {
          e.preventDefault();
          if (value.trim()) onAccept(value);
        }}
      >
        <Field label={how.label}>
          {how.long ? (
            <Textarea
              rows={3}
              value={value}
              placeholder={how.placeholder}
              onChange={(e) => setValue(e.target.value)}
            />
          ) : (
            <Input value={value} placeholder={how.placeholder} onChange={(e) => setValue(e.target.value)} />
          )}
        </Field>
        <div className="flex flex-wrap gap-2">
          <Button
            type="submit"
            variant="primary"
            size="sm"
            icon="check"
            disabled={!value.trim() || value.trim() === (how.start ?? '').trim()}
          >
            {t.save}
          </Button>
          {skip}
        </div>
      </form>
    );

  if (how.kind === 'entry')
    return <AddEntry start={how.start} skip={skip} onAdd={(d) => onAccept(JSON.stringify(d))} />;

  if (how.kind === 'dates')
    return (
      <form
        className="flex flex-col gap-3"
        onSubmit={(e) => {
          e.preventDefault();
          onAccept([from.trim(), to.trim()].filter(Boolean).join(' – '));
        }}
      >
        <div className="grid grid-cols-2 gap-3">
          <Field label={text.dates.start}>
            <Input
              value={from}
              placeholder={text.dates.startPlaceholder}
              onChange={(e) => setFrom(e.target.value)}
            />
          </Field>
          <Field label={text.dates.end}>
            <Input
              value={to}
              placeholder={text.dates.endPlaceholder}
              onChange={(e) => setTo(e.target.value)}
            />
          </Field>
        </div>
        <div className="flex flex-wrap gap-2">
          <Button
            type="submit"
            variant="primary"
            size="sm"
            icon="check"
            disabled={!to.trim() && !from.trim()}
          >
            {t.save}
          </Button>
          {skip}
        </div>
      </form>
    );

  return (
    <>
      {f.before && <Quote label={t.now} value={f.before} />}
      <div className="flex flex-wrap gap-2">
        <Button variant="primary" size="sm" onClick={() => onAccept()}>
          {how.kind === 'act' ? how.label : t.openEditor}
        </Button>
        {skip}
      </div>
    </>
  );
}

function Quote({ label, value, good = false }: { label: string; value: string; good?: boolean }) {
  return (
    <div className={cn('border-l-2 pl-3 text-sm', good ? 'border-success' : 'border-line-strong text-ink-2')}>
      <p className={cn('text-xs font-medium', good ? 'text-success' : 'text-ink-3')}>{label}</p>
      {value.split('\n').map((line, i, a) => (
        <p key={i} className="break-words">
          {a.length > 1 && good ? `• ${line}` : line}
        </p>
      ))}
    </div>
  );
}
