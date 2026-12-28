import { useQuery } from '@tanstack/react-query';
import { type ReactNode, useDeferredValue, useEffect, useMemo, useState } from 'react';
import { ingestionApi } from '@/api/ingestion';
import { matchingApi } from '@/api/matching';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { Field, Select, Textarea } from '@/components/ui/Field';
import { Icon } from '@/components/ui/Icon';
import { Panel } from '@/components/ui/Page';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { resume as resumeText } from '@/i18n/resume';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { analyze, type Check } from './ats';
import { asWritten } from './tailor';
import { addSkill } from './addSkill';
import { withRead } from './model';
import { useResume } from './storage';

const t = resumeText.ats;

const band = (score: number) => (score >= 80 ? 'strong' : score >= 60 ? 'fair' : 'weak');
const bandTone = { strong: 'text-success', fair: 'text-warm', weak: 'text-hot' } as const;

/** Checks the CV against a job, on this device: keywords first, then layout and writing. */
export function AtsTab({
  postingId,
  onOpenEditor,
  onPick,
  pickedActions,
}: {
  postingId?: string | null;
  onOpenEditor: () => void;
  /** Told when the person picks one of their matches, so the page can keep it in the address. */
  onPick?: (postingId: string) => void;
  /** Actions for the picked match, shown under the picker (Tailor my CV for this job). */
  pickedActions?: (postingId: string) => ReactNode;
}) {
  const toast = useToast();
  const [resume, setResume] = useResume();
  const [job, setJob] = useState('');
  const [picked, setPicked] = useState(postingId ?? '');
  const deferredJob = useDeferredValue(job);

  const matches = useQuery({
    queryKey: qk.matches.list({ limit: 30 }),
    queryFn: ({ signal }) => matchingApi.list({ limit: 30 }, null, signal),
  });
  const posting = useQuery({
    queryKey: qk.posting(picked),
    queryFn: ({ signal }) => ingestionApi.posting(picked, signal),
    enabled: Boolean(picked),
  });
  useEffect(() => {
    if (posting.data?.description) setJob(posting.data.description);
  }, [posting.data]);

  const report = useMemo(() => (resume ? analyze(resume, deferredJob) : null), [resume, deferredJob]);

  if (!resume || !report) {
    return (
      <EmptyState
        icon="file"
        title={t.noResume}
        body={t.noResumeBody}
        action={
          <Button variant="primary" onClick={onOpenEditor}>
            {t.openEditor}
          </Button>
        }
      />
    );
  }

  // As the job writes them: "SAP", not the "sap" they are compared by.
  const spelled = (term: string) => asWritten(term, deferredJob);
  const add = (term: string) => {
    const before = resume;
    const next = addSkill(resume, term, deferredJob);
    if (!setResume(withRead(next, resume))) {
      toast.show(resumeText.saveFailed, 'error', { durationMs: 10000 });
      return;
    }
    toast.show(fmt(t.added, { skill: spelled(term) }), 'success', {
      action: { label: en.app.undo, onClick: () => setResume(before) },
    });
  };

  const ranked = [...report.checks].sort((a, b) => b.weight * (1 - b.score) - a.weight * (1 - a.score));
  const toFix = ranked.filter((c) => c.fixes.length > 0);
  const passed = ranked.filter((c) => c.fixes.length === 0);
  const found = report.keywords.filter((k) => k.found);
  // Only named skills are listed as missing; repeated plain words still count in the score but read
  // as noise on their own ("graduated", "technical").
  const missing = report.keywords.filter((k) => !k.found && k.skill);
  const scoreBand = band(report.score);

  return (
    <div className="grid gap-6 lg:grid-cols-[minmax(0,5fr)_minmax(0,7fr)] lg:items-start">
      <div className="flex flex-col gap-4">
        <p className="text-ink-2">{t.lede}</p>
        {matches.data && matches.data.items.length > 0 && (
          <Field label={t.pickMatch}>
            <Select
              value={picked}
              onChange={(e) => {
                setPicked(e.target.value);
                onPick?.(e.target.value);
              }}
            >
              <option value="">{t.pickNone}</option>
              {matches.data.items.map((m) => (
                <option key={m.postingId} value={m.postingId}>
                  {m.companyName ? `${m.title} · ${m.companyName}` : m.title}
                </option>
              ))}
            </Select>
          </Field>
        )}
        {picked && pickedActions?.(picked)}
        {posting.isFetching && <p className="text-sm text-ink-3">{t.loadingPosting}</p>}
        {picked && posting.isSuccess && !posting.data.description && (
          <p className="text-sm text-warm">{t.noDescription}</p>
        )}
        <Field label={matches.data?.items.length ? t.jobOr : t.job} hint={t.jobHint}>
          <Textarea rows={7} value={job} onChange={(e) => setJob(e.target.value)} />
        </Field>
      </div>

      <div className="flex flex-col gap-4" aria-live="polite">
        <Panel className={cn('grid divide-x divide-line', report.keywordScore !== null && 'grid-cols-3')}>
          <Score
            label={report.keywordScore === null ? t.scoreFormatOnly : t.score}
            value={report.score}
            note={t.bands[scoreBand]}
            tone={bandTone[scoreBand]}
            big
          />
          {/* Without a job the score is the format's own, so showing its parts would say it twice. */}
          {report.keywordScore !== null && (
            <>
              <Score label={t.keywords} value={report.keywordScore} />
              <Score label={t.format} value={report.formatScore} />
            </>
          )}
        </Panel>

        <Panel className="p-4 md:p-5">
          <h2 className="mb-3 text-lg font-semibold">{t.keywords}</h2>
          {report.keywords.length === 0 ? (
            <p className="text-sm text-ink-3">{t.noKeywords}</p>
          ) : (
            <div className="grid gap-4 sm:grid-cols-2">
              <KeywordList
                title={`${t.missing} (${missing.length})`}
                items={missing.map((k) => k.term)}
                found={false}
                onAdd={add}
                nameOf={spelled}
              />
              <KeywordList
                title={`${t.found} (${found.length})`}
                items={found.map((k) => k.term)}
                found
                nameOf={spelled}
              />
              <p className="text-sm text-ink-3 sm:col-span-2">
                {missing.length ? t.missingHint : t.allFound}
              </p>
            </div>
          )}
        </Panel>

        <Panel className="overflow-hidden">
          <div className="flex flex-wrap items-center justify-between gap-2 px-4 py-3 md:px-5">
            <h2 className="text-lg font-semibold">{t.fixes}</h2>
            {toFix.length > 0 ? (
              <Button size="sm" onClick={onOpenEditor}>
                {t.fixInStudio}
              </Button>
            ) : (
              <span className="text-sm text-ink-3">
                {fmt(t.words, { n: report.words, b: report.bulletCount })}
              </span>
            )}
          </div>
          {toFix.length === 0 ? (
            <p className="border-t border-line px-4 py-4 text-sm text-ink-2 md:px-5">{t.allGood}</p>
          ) : (
            <ul className="divide-y divide-line border-t border-line">
              {toFix.map((c) => (
                <CheckRow key={c.id} check={c} />
              ))}
            </ul>
          )}
          {passed.length > 0 && (
            <p className="border-t border-line px-4 py-3 text-sm text-ink-3 md:px-5">
              <span className="font-medium text-ink-2">{t.passed}:</span>{' '}
              {passed.map((c) => t.checks[c.id]).join(', ')}
            </p>
          )}
        </Panel>
      </div>
    </div>
  );
}

function Score({
  label,
  value,
  note,
  tone,
  big = false,
}: {
  label: string;
  value: number | null;
  note?: string;
  tone?: string;
  big?: boolean;
}) {
  return (
    <div className="flex flex-col gap-0.5 p-4">
      <span className="text-sm text-ink-2">{label}</span>
      <span className={cn('font-semibold figure-nums', big ? 'text-4xl' : 'text-2xl', tone)}>
        {value ?? '–'}
        <span className="sr-only"> {t.outOf}</span>
      </span>
      {note && <span className={cn('text-sm font-medium', tone)}>{note}</span>}
    </div>
  );
}

function KeywordList({
  title,
  items,
  found,
  onAdd,
  nameOf,
}: {
  title: string;
  items: string[];
  found: boolean;
  /** Puts a missing skill in the CV, when the person says they have it. */
  onAdd?: (term: string) => void;
  nameOf: (term: string) => string;
}) {
  return (
    <div>
      <h3 className="mb-1.5 text-sm font-medium text-ink-2">{title}</h3>
      {items.length === 0 ? (
        <p className="text-sm text-ink-3">–</p>
      ) : (
        <ul className="flex flex-col gap-1">
          {items.map((k) => (
            <li key={k} className="flex items-center gap-2 text-sm">
              <Icon name={found ? 'check' : 'x'} size={14} className={found ? 'text-success' : 'text-hot'} />
              <span className="min-w-0 flex-1">{nameOf(k)}</span>
              {onAdd && (
                <Button
                  size="sm"
                  variant="ghost"
                  aria-label={fmt(t.haveLabel, { skill: nameOf(k) })}
                  onClick={() => onAdd(k)}
                >
                  {t.have}
                </Button>
              )}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function CheckRow({ check }: { check: Check }) {
  const pct = Math.round(check.score * 100);
  return (
    <li className="flex flex-col gap-1.5 px-4 py-3 md:px-5">
      <div className="flex items-center justify-between gap-3">
        <span className="font-medium">{t.checks[check.id]}</span>
        <span
          className={cn(
            'text-sm tabular-nums',
            pct >= 80 ? 'text-ink-3' : pct >= 50 ? 'text-warm' : 'text-hot',
          )}
        >
          {pct}%
        </span>
      </div>
      <ul className="flex list-disc flex-col gap-1 pl-5 text-sm text-ink-2">
        {check.fixes.map((f) => (
          <li key={f}>{f}</li>
        ))}
      </ul>
    </li>
  );
}
