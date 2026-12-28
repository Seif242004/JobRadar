import { useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router';
import type { Posting } from '@/api/ingestion';
import { Button, ButtonLink } from '@/components/ui/Button';
import { Dialog } from '@/components/ui/Dialog';
import { Disclosure } from '@/components/ui/Disclosure';
import { Icon } from '@/components/ui/Icon';
import { useProfile } from '@/features/matches/useProfile';
import { chosenFields } from '@/features/onboarding/careerFields';
import { useCvLibrary, versionName } from '@/features/resume/library';
import { rankVersions, type JobForTailoring } from '@/features/resume/tailor';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { interview as t } from '@/i18n/interview';
import { resume as resumeText } from '@/i18n/resume';
import { cn } from '@/lib/cn';
import { keepReady, questionsFor, readyFor, type Group, type Question } from './prepare';

const GROUPS: readonly Group[] = ['you', 'cv', 'job', 'field'];

/**
 * Practice for one interview: the questions this job and this CV invite, what a good answer covers, and
 * which are ready. Everything is worked out on the device; what is ticked stays there too.
 */
export function InterviewDialog({
  posting,
  pay,
  open,
  onClose,
}: {
  posting: Posting;
  pay?: string | null | undefined;
  open: boolean;
  onClose: () => void;
}) {
  const versions = useCvLibrary();
  const profile = useProfile();
  const job = useMemo<JobForTailoring>(
    () => ({
      title: posting.title,
      company: posting.companyName ?? '',
      text: [posting.title, posting.description].filter(Boolean).join('\n'),
    }),
    [posting],
  );
  const best = useMemo(() => rankVersions(versions, job)[0]?.version, [versions, job]);
  const fields = profile.data?.preferences.fields;
  const questions = useMemo(
    () => questionsFor({ job, resume: best?.resume ?? null, fields: chosenFields(fields), pay }),
    [job, best, fields, pay],
  );
  const [ready, setReady] = useState<ReadonlySet<string>>(() => new Set(readyFor(posting.id)));
  const mark = (id: string, on: boolean) => {
    const next = new Set(ready);
    if (on) next.add(id);
    else next.delete(id);
    setReady(next);
    keepReady(posting.id, [...next]);
  };
  const left = questions.filter((q) => !ready.has(q.id));
  /** The questions of this round, in order; null while the whole list shows. */
  const [round, setRound] = useState<{ ids: string[]; at: number } | null>(null);
  const current = round ? questions.find((q) => q.id === round.ids[round.at]) : undefined;
  const start = () => {
    const ids = (left.length ? left : questions).map((q) => q.id);
    setRound({ ids, at: 0 });
  };
  const forward = () => setRound((r) => (r && r.at + 1 < r.ids.length ? { ...r, at: r.at + 1 } : null));
  const readyCount = questions.length - left.length;
  const close = () => {
    setRound(null);
    onClose();
  };

  return (
    <Dialog
      open={open}
      onClose={close}
      title={t.title}
      wide
      footer={
        current ? (
          <>
            <Button variant="ghost" onClick={forward}>
              {t.next}
            </Button>
            <Button
              variant="primary"
              icon="check"
              onClick={() => {
                mark(current.id, true);
                forward();
              }}
            >
              {t.gotIt}
            </Button>
          </>
        ) : (
          <Button variant="primary" onClick={start}>
            {left.length ? t.practise : t.again}
          </Button>
        )
      }
    >
      <div className="flex flex-col gap-5">
        <div className="flex flex-col gap-1">
          <p className="font-medium text-ink">
            {[posting.title, posting.companyName].filter(Boolean).join(' · ')}
          </p>
          {!current && (
            <p className="text-sm text-ink-2">
              {best
                ? fmt(t.lede, { cv: versionName(best, versions.indexOf(best), resumeText.library.first) })
                : t.ledeNoCv}
            </p>
          )}
          <div className="mt-2 flex items-center gap-3">
            <span aria-hidden className="h-1.5 flex-1 overflow-hidden rounded-full bg-raised">
              <span
                className="block h-full rounded-full bg-success transition-[width] duration-[var(--duration-slow)]"
                style={{ width: `${questions.length ? (readyCount / questions.length) * 100 : 0}%` }}
              />
            </span>
            <p className="shrink-0 text-sm text-ink-2" role="status">
              {left.length ? fmt(t.ready, { n: readyCount, of: questions.length }) : t.done}
            </p>
          </div>
        </div>

        {current ? (
          <Practice key={current.id} question={current} onList={() => setRound(null)} />
        ) : (
          <>
            {GROUPS.map((g) => {
              const items = questions.filter((q) => q.group === g);
              if (items.length === 0) return null;
              return (
                <section key={g} aria-labelledby={`iv-${g}`} className="flex flex-col gap-2">
                  <h3 id={`iv-${g}`} className="font-sans text-base font-semibold tracking-normal">
                    {t.groups[g]}
                  </h3>
                  <ul className="divide-y divide-line rounded-md border border-line">
                    {items.map((q) => {
                      const on = ready.has(q.id);
                      return (
                        <li key={q.id} className="flex items-start">
                          <button
                            type="button"
                            role="checkbox"
                            aria-checked={on}
                            aria-label={fmt(t.markReady, { question: q.ask })}
                            onClick={() => mark(q.id, !on)}
                            className="press flex h-12 w-11 shrink-0 items-center justify-center"
                          >
                            <span
                              className={cn(
                                'flex size-5 items-center justify-center rounded-full border',
                                on ? 'border-success bg-success text-surface' : 'border-ink-3',
                              )}
                            >
                              {on && <Icon name="check" size={12} strokeWidth={3} />}
                            </span>
                          </button>
                          <Disclosure
                            className="min-w-0 flex-1 pr-3"
                            summaryClass="py-3"
                            summary={
                              <span dir="auto" className={cn('block', on ? 'text-ink-2' : 'text-ink')}>
                                {q.ask}
                              </span>
                            }
                          >
                            <Cover lines={q.cover} className="pb-3.5" />
                          </Disclosure>
                        </li>
                      );
                    })}
                  </ul>
                </section>
              );
            })}
            <Tips title={t.askTitle} lede={t.askLede} items={t.ask} />
            <Tips title={t.dayTitle} items={t.day} />
            <div className="flex flex-wrap gap-2">
              <ButtonLink
                size="sm"
                icon="chat"
                to={`/copilot?postingId=${encodeURIComponent(posting.id)}`}
                onClick={close}
              >
                {t.copilot}
              </ButtonLink>
            </div>
            {!best && (
              <Link to="/cv" onClick={close} className="w-fit font-medium text-accent-strong hover:underline">
                {en.posting.skills.openStudio}
              </Link>
            )}
          </>
        )}
      </div>
    </Dialog>
  );
}

function Cover({ lines, className = '' }: { lines: string[]; className?: string }) {
  return (
    <div className={`flex flex-col gap-1.5 text-sm text-ink-2 ${className}`}>
      {lines.map((l) => (
        <p key={l} dir="auto">
          {l}
        </p>
      ))}
    </div>
  );
}

function Tips({ title, lede, items }: { title: string; lede?: string; items: readonly string[] }) {
  return (
    <section className="flex flex-col gap-1.5">
      <h3 className="font-sans text-base font-semibold tracking-normal">{title}</h3>
      {lede && <p className="text-sm text-ink-3">{lede}</p>}
      <ul className="flex list-disc flex-col gap-1.5 pl-5 text-sm text-ink-2">
        {items.map((i) => (
          <li key={i}>{i}</li>
        ))}
      </ul>
    </section>
  );
}

/** One question at a time, with what to cover kept shut until the person has tried. */
function Practice({ question, onList }: { question: Question; onList: () => void }) {
  const [shown, setShown] = useState(false);
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => heading.current?.focus(), []);
  return (
    <div className="flex min-h-56 flex-col gap-4">
      <h3
        ref={heading}
        tabIndex={-1}
        dir="auto"
        className="text-xl leading-snug font-semibold text-ink outline-none"
      >
        {question.ask}
      </h3>
      <Clock />
      {shown ? (
        <Cover lines={question.cover} />
      ) : (
        <Button className="w-fit" onClick={() => setShown(true)}>
          {t.show}
        </Button>
      )}
      <Button variant="ghost" size="sm" icon="chevronLeft" className="mt-auto -ml-3 w-fit" onClick={onList}>
        {t.backToList}
      </Button>
    </div>
  );
}

function Clock() {
  const [seconds, setSeconds] = useState(0);
  useEffect(() => {
    const id = setInterval(() => setSeconds((s) => s + 1), 1000);
    return () => clearInterval(id);
  }, []);
  const time = `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
  return (
    <p className="text-sm text-ink-2">
      {t.timer} <span className={seconds > 120 ? 'figure text-warm' : 'figure'}>{fmt(t.time, { time })}</span>
    </p>
  );
}
