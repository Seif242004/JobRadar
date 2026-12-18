import { useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router';
import { labelOf } from '@/api/common';
import { ingestionApi } from '@/api/ingestion';
import { qk } from '@/api/queryKeys';
import { levelOf, matchingApi, type MatchSummary } from '@/api/matching';
import { isNewJob } from '@/components/domain/bands';
import { FitMark } from '@/components/domain/FitMark';
import { FitScore } from '@/components/domain/FitScore';
import { Icon } from '@/components/ui/Icon';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { formatAge, formatDate } from '@/lib/time';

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

/** One match in a list: fit, title, where, how fresh, and the one-line reason from the ranker. */
export function MatchRow({
  match,
  cvReady = false,
}: {
  match: MatchSummary;
  /** A READY tailored CV exists for this posting (from the CV versions list). */
  cvReady?: boolean;
}) {
  const saved = match.feedback === 'SAVED';
  const remote = labelOf(en.remote, match.remotePolicy);
  const tags = facetTags(match);
  const queryClient = useQueryClient();
  // Doherty threshold: start loading the posting as soon as intent shows (hover, touch, focus), so
  // the page is usually ready by the time the tap lands.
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
  return (
    <Link
      to={`/postings/${match.postingId}`}
      viewTransition
      onPointerEnter={prefetch}
      onTouchStart={prefetch}
      onFocus={prefetch}
      className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 px-4 py-4 hover:bg-raised sm:grid-cols-[auto_1fr_auto] md:px-5"
    >
      <FitScore fit={match.fitScore} className="row-span-2 mt-0.5" />
      <div className="min-w-0">
        {/* Expand the same element: this title becomes the posting page's heading. */}
        <h3
          className="truncate font-sans text-base font-semibold tracking-normal text-ink"
          style={{ viewTransitionName: `posting-${match.postingId}` }}
        >
          {match.title}
        </h3>
        <p className="flex flex-wrap gap-x-3 text-sm text-ink-2">
          <span>{match.companyName}</span>
          {match.location && <span>{match.location}</span>}
          {remote && <span>{remote}</span>}
        </p>
      </div>
      <div className="col-start-2 flex flex-wrap items-center gap-x-3 gap-y-1 text-sm sm:col-start-3 sm:row-start-1 sm:justify-end">
        <FitMark level={levelOf(match)} />
        {isNewJob(match.ageMinutes) && (
          <span className="rounded-full bg-accent-soft px-2 py-0.5 text-xs font-medium text-ink">
            {en.newJob}
          </span>
        )}
        <time className="figure text-xs text-ink-3" dateTime={`PT${Math.round(match.ageMinutes)}M`}>
          {formatAge(match.ageMinutes)}
        </time>
      </div>
      {match.reason && (
        <p className="col-start-2 line-clamp-2 text-sm text-ink-2 sm:col-span-2">{match.reason}</p>
      )}
      {tags.length > 0 && (
        <ul className="col-start-2 flex flex-wrap gap-1.5 sm:col-span-2">
          {tags.map((tag) => (
            <li
              key={tag.label}
              className={
                tag.student
                  ? 'rounded-full bg-accent-soft px-2 py-0.5 text-xs text-ink'
                  : 'rounded-full border border-line px-2 py-0.5 text-xs text-ink-2'
              }
            >
              {tag.label}
            </li>
          ))}
        </ul>
      )}
      {(saved || cvReady || match.deadline) && (
        <div className="col-start-2 flex flex-wrap gap-x-4 gap-y-1 text-sm sm:col-span-2">
          {match.deadline && (
            <span className="inline-flex items-center gap-1 text-deadline">
              {fmt(en.posting.deadline, { date: formatDate(match.deadline) })}
            </span>
          )}
          {saved && (
            <span className="inline-flex items-center gap-1 text-ink-2">
              <Icon name="bookmark" size={14} />
              {en.matches.saved}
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
    </Link>
  );
}
