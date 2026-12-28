import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef } from 'react';
import { Link } from 'react-router';
import { labelOf } from '@/api/common';
import { ingestionApi } from '@/api/ingestion';
import { qk } from '@/api/queryKeys';
import { levelOf, matchingApi, type MatchSummary } from '@/api/matching';
import { isNewJob } from '@/components/domain/bands';
import { FitMark } from '@/components/domain/FitMark';
import { FitScore } from '@/components/domain/FitScore';
import { Icon } from '@/components/ui/Icon';
import { Joined } from '@/components/ui/Joined';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { formatAge, formatDeadline } from '@/lib/time';
import { useOpened } from './opened';

/** How long a mouse rests on a card before its job is fetched. */
const INTENT_MS = 150;

const STUDENT_KINDS = ['INTERNSHIP', 'WORKING_STUDENT', 'GRADUATE_PROGRAM'];

/** Small labels for what the filters care about: the kind of job, the level and the pay. */
function facetTags(m: MatchSummary): { label: string; student: boolean }[] {
  const out: { label: string; student: boolean }[] = [];
  if (m.kind && m.kind !== 'FULL_TIME') {
    out.push({ label: en.kinds[m.kind] ?? m.kind, student: STUDENT_KINDS.includes(m.kind) });
  }
  const studentKind = m.kind === 'INTERNSHIP' || m.kind === 'WORKING_STUDENT';
  if (m.seniority && m.seniority !== 'UNKNOWN' && !studentKind) {
    out.push({ label: en.seniorities[m.seniority] ?? m.seniority, student: false });
  }
  if (m.forStudents && !studentKind && m.kind !== 'GRADUATE_PROGRAM') {
    out.push({ label: en.matches.openToStudents, student: true });
  }
  if (m.salary) out.push({ label: fmt(en.matches.payShown, { salary: m.salary }), student: false });
  return out;
}

/**
 * One match as a card: fit, title, where, a short brief of the job, how fresh, and the reason from
 * the ranker, with
 * Save and Hide on the card itself so the common actions never need the job page.
 */
export function MatchRow({
  match,
  cvReady = false,
  onSave,
  onHide,
  onPutBack,
  compact,
}: {
  match: MatchSummary;
  /**
   * A short card for the Radar's lists: title, company, fit and the one date its list is about, without
   * the brief, reason or tags.
   */
  compact?: 'age' | 'deadline' | undefined;
  /** A READY tailored CV exists for this posting (from the CV versions list). */
  cvReady?: boolean;
  /** Save or unsave from the card's bookmark. */
  onSave: (match: MatchSummary) => void;
  /** Hide from the card's eye button. */
  onHide: (match: MatchSummary) => void;
  /** Takes back a skip or a hide, where those jobs are listed. */
  onPutBack?: ((match: MatchSummary) => void) | undefined;
}) {
  const saved = match.feedback === 'SAVED';
  const skipped = match.feedback === 'SKIPPED';
  const hidden = match.feedback === 'HIDDEN';
  const opened = useOpened().has(match.postingId);
  // "Not stated" is no reason to cut the company's name short.
  const remote = match.remotePolicy === 'UNKNOWN' ? null : labelOf(en.remote, match.remotePolicy);
  const tags = facetTags(match);
  const queryClient = useQueryClient();
  // Doherty threshold: start loading the posting once a mouse or the focus rests on the card. Not at
  // once and not on touch: scrolling a list brushes over every card, and asking for each one kept a
  // small server busy for seconds. The page itself opens with what the card shows (knownMatch).
  const prefetch = () => {
    const id = match.postingId;
    // A failed prefetch is harmless: the page fetches again and shows its own error.
    queryClient
      .query({
        queryKey: qk.posting(id),
        queryFn: ({ signal }) => ingestionApi.posting(id, signal),
        staleTime: 30_000,
      })
      .catch(() => undefined);
    queryClient
      .query({
        queryKey: qk.matches.detail(id),
        queryFn: ({ signal }) => matchingApi.detail(id, signal),
        staleTime: 30_000,
      })
      .catch(() => undefined);
  };
  const rest = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  const cancel = () => {
    clearTimeout(rest.current);
  };
  const soon = () => {
    cancel();
    rest.current = setTimeout(prefetch, INTENT_MS);
  };
  useEffect(() => cancel, []);
  const title = match.title;
  return (
    <div
      onPointerEnter={(e) => {
        if (e.pointerType === 'mouse') soon();
      }}
      onPointerLeave={cancel}
      className={cn(
        'group relative flex gap-3 hover:bg-raised sm:gap-4',
        compact ? 'p-3.5 sm:p-4' : 'p-4 sm:p-5',
      )}
    >
      <FitScore fit={match.fitScore} className="mt-1 shrink-0" />
      <div className="flex min-w-0 flex-1 flex-col gap-2">
        <div className="min-w-0">
          {/* Expand the same element: this title becomes the posting page's heading. The link
            stretches over the whole card, so a tap anywhere opens the job; the buttons sit above it. */}
          <h3
            className={cn(
              'line-clamp-2 font-sans text-lg leading-snug font-semibold tracking-normal',
              opened || skipped || hidden ? 'text-ink-2' : 'text-ink',
            )}
            dir="auto"
            style={{ viewTransitionName: `posting-${match.postingId}` }}
          >
            <Link
              to={`/postings/${match.postingId}`}
              viewTransition
              onFocus={soon}
              onBlur={cancel}
              className="outline-none after:absolute after:inset-0 focus-visible:after:shadow-[inset_0_0_0_2px_var(--accent)]"
            >
              {title}
            </Link>
          </h3>
          {/* One line, as job apps do: company, place and arrangement joined, cut at the edge. */}
          <p className="mt-0.5 truncate text-sm text-ink-2">
            <Joined parts={[match.companyName, match.location, remote]} />
          </p>
        </div>
        {/* A taste of the job itself, as job boards show under the title, so a card can be judged
            without opening it. */}
        {!compact && match.brief && (
          <p dir="auto" className="line-clamp-2 text-sm text-ink-2 sm:line-clamp-3">
            {match.brief}
          </p>
        )}
        <div
          className={cn(
            'flex flex-wrap items-center gap-y-1 text-sm',
            compact ? 'gap-x-2' : 'gap-x-2 sm:gap-x-3',
          )}
        >
          <FitMark level={levelOf(match)} />
          {match.feedback === 'APPLIED' && (
            <span className="inline-flex items-center gap-1 text-xs font-medium text-ink">
              <Icon name="check" size={14} />
              {en.matches.applied}
            </span>
          )}
          {(skipped || hidden) && (
            <span className="inline-flex items-center gap-1 text-xs font-medium text-ink">
              <Icon name={hidden ? 'eyeOff' : 'skip'} size={14} />
              {hidden ? en.matches.hidden : en.matches.skipped}
            </span>
          )}
          {compact === 'deadline' && match.deadline && (
            <span className="whitespace-nowrap text-deadline">{formatDeadline(match.deadline)}</span>
          )}
          {compact !== 'deadline' && !opened && isNewJob(match.ageMinutes) && (
            <span className="rounded-full bg-accent-soft px-2 py-0.5 text-xs font-medium text-ink">
              {en.newJob}
            </span>
          )}
          {compact !== 'deadline' && (
            <time
              className="text-xs whitespace-nowrap text-ink-3 tabular-nums"
              dateTime={`PT${Math.round(match.ageMinutes)}M`}
            >
              {formatAge(match.ageMinutes)}
            </time>
          )}
          {opened && <span className="text-xs text-ink-3">{en.matches.opened}</span>}
        </div>
        {!compact && match.reason && (
          <p className="line-clamp-2 border-l-2 border-accent-soft pl-2.5 text-sm text-ink">{match.reason}</p>
        )}
        {!compact && tags.length > 0 && (
          <ul className="flex flex-wrap gap-1.5">
            {tags.map((tag) => (
              <li
                key={tag.label}
                className={
                  tag.student
                    ? 'rounded-full bg-accent-soft px-2.5 py-0.5 text-xs text-ink'
                    : 'rounded-full border border-line px-2.5 py-0.5 text-xs text-ink-2'
                }
              >
                {tag.label}
              </li>
            ))}
          </ul>
        )}
        {!compact && (cvReady || match.deadline) && (
          <div className="flex flex-wrap gap-x-4 gap-y-1 text-sm">
            {match.deadline && (
              <span className="inline-flex items-center gap-1 text-deadline">
                {formatDeadline(match.deadline)}
              </span>
            )}
            {cvReady && (
              <span className="inline-flex items-center gap-1 text-ink-2">
                <Icon name="file" size={14} />
                {en.matches.cvReady}
              </span>
            )}
          </div>
        )}
      </div>
      <div className="relative z-10 -my-1.5 flex shrink-0 flex-col items-center gap-0.5">
        <button
          type="button"
          data-act="save"
          aria-pressed={saved}
          aria-label={fmt(en.matches.saveJob, { title })}
          title={saved ? en.posting.unsave : en.posting.save}
          onClick={() => {
            onSave(match);
          }}
          className={cn(
            'press inline-flex size-11 items-center justify-center rounded-full hover:bg-surface',
            saved ? 'text-accent-strong' : 'text-ink-3 hover:text-ink',
          )}
        >
          <Icon
            key={saved ? 'on' : 'off'}
            name="bookmark"
            size={20}
            fill={saved ? 'currentColor' : 'none'}
            className={saved ? 'save-pop' : undefined}
          />
        </button>
        {(skipped || hidden) && onPutBack ? (
          <button
            type="button"
            aria-label={fmt(en.matches.putBackJob, { title })}
            title={en.matches.putBack}
            onClick={() => {
              onPutBack(match);
            }}
            className="press inline-flex size-11 items-center justify-center rounded-full text-ink-2 hover:bg-surface hover:text-ink"
          >
            <Icon name="retry" size={20} />
          </button>
        ) : (
          <button
            type="button"
            data-act="hide"
            aria-label={fmt(en.matches.hideJob, { title })}
            title={en.posting.hide}
            onClick={() => {
              onHide(match);
            }}
            className="press inline-flex size-11 items-center justify-center rounded-full text-ink-3 hover:bg-surface hover:text-ink"
          >
            <Icon name="eyeOff" size={20} />
          </button>
        )}
      </div>
    </div>
  );
}
