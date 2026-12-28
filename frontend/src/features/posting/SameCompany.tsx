import { useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router';
import type { MatchSummary } from '@/api/matching';
import { qk } from '@/api/queryKeys';
import { FitMark } from '@/components/domain/FitMark';
import { levelOf } from '@/api/matching';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { formatAge } from '@/lib/time';

const t = en.posting.sameCompany;
const MOST = 3;

interface Listed {
  items?: MatchSummary[];
  pages?: { items: MatchSummary[] }[];
}

/**
 * The company's other jobs that match: those this device already lists, and the way to all of them. It asks
 * the server for nothing, so opening a job costs no more than before.
 */
export function SameCompany({ postingId, company }: { postingId: string; company: string }) {
  const client = useQueryClient();
  const key = company.trim().toLowerCase();
  const known = new Map<string, MatchSummary>();
  for (const [, data] of client.getQueriesData<Listed>({ queryKey: qk.matches.all }))
    for (const m of data?.items ?? data?.pages?.flatMap((p) => p.items) ?? [])
      if (m.postingId !== postingId && m.companyName?.trim().toLowerCase() === key && !m.feedback)
        known.set(m.postingId, m);
  const jobs = [...known.values()].sort((a, b) => (b.fitScore ?? -1) - (a.fitScore ?? -1)).slice(0, MOST);
  return (
    <section aria-labelledby="same-company" className="flex flex-col gap-3 border-t border-line pt-6">
      <h2 id="same-company" className="text-xl font-semibold">
        {fmt(t.title, { company })}
      </h2>
      {jobs.length > 0 && (
        <ul className="divide-y divide-line rounded-lg border border-line bg-surface">
          {jobs.map((m) => (
            <li key={m.postingId}>
              <Link
                to={`/postings/${m.postingId}`}
                className="flex min-h-11 items-center justify-between gap-3 px-4 py-2.5 hover:bg-raised"
              >
                <span className="min-w-0">
                  <span dir="auto" className="block truncate font-medium text-ink">
                    {m.title}
                  </span>
                  <span className="block truncate text-sm text-ink-3">
                    {[m.location, formatAge(m.ageMinutes)].filter(Boolean).join(' · ')}
                  </span>
                </span>
                <span className="shrink-0">
                  <FitMark level={levelOf(m)} />
                </span>
              </Link>
            </li>
          ))}
        </ul>
      )}
      <Link
        to={`/matches?band=ALL&company=${encodeURIComponent(company)}`}
        className="inline-flex min-h-11 w-fit items-center text-sm font-medium text-accent-strong hover:underline"
      >
        {fmt(t.all, { company })}
      </Link>
    </section>
  );
}
