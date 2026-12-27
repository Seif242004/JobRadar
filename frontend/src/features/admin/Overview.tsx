import { useQuery } from '@tanstack/react-query';
import type { ReactNode } from 'react';
import { Link } from 'react-router';
import { adminApi } from '@/api/admin';
import { ingestionApi } from '@/api/ingestion';
import { qk } from '@/api/queryKeys';
import { ErrorState } from '@/components/ui/ErrorState';
import { Icon } from '@/components/ui/Icon';
import { Panel } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { admin as t } from '@/i18n/admin';
import { fmt } from '@/i18n/fmt';
import { ApiError } from '@/lib/http/errors';
import { formatAgeSince } from '@/lib/time';
import { groupOf, percentFull, problems } from './health';

const count = (n: number) => n.toLocaleString('en-GB');
const mb = (bytes: number) => count(Math.round(bytes / 1_000_000));

/** An older server has no counts yet: that is not an error worth a red box. */
const notThere = (e: unknown) => e instanceof ApiError && e.status === 404;

/** The state of the whole thing at a glance; each number opens the tab behind it. */
export function Overview() {
  const overview = useQuery({
    queryKey: qk.admin.overview,
    queryFn: ({ signal }) => adminApi.overview(signal),
    retry: (n, e) => !notThere(e) && n < 2,
  });
  const sources = useQuery({ queryKey: qk.sources, queryFn: ({ signal }) => ingestionApi.sources(signal) });
  const stats = useQuery({
    queryKey: qk.sourceStats,
    queryFn: ({ signal }) => ingestionApi.sourceStats(signal),
    retry: (n, e) => !notThere(e) && n < 2,
  });
  const o = overview.data;
  const s = stats.data;
  const listed = (sources.data ?? []).filter((x) => groupOf(x) !== 'off');
  const on = listed.filter((x) => !x.paused).length;
  const todo = problems(sources.data, s, o);

  if (sources.isPending || (overview.isPending && stats.isPending)) {
    return (
      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        {[1, 2, 3, 4].map((n) => (
          <Skeleton key={n} className="h-28" />
        ))}
      </div>
    );
  }
  if (sources.isError) return <ErrorState error={sources.error} onRetry={() => void sources.refetch()} />;
  if (overview.isError && !notThere(overview.error)) {
    return <ErrorState error={overview.error} onRetry={() => void overview.refetch()} />;
  }
  return (
    <>
      <Panel aria-labelledby="admin-attention" className="p-5 md:p-6">
        <h2 id="admin-attention" className="text-xl font-semibold">
          {t.attention}
        </h2>
        {todo.length === 0 ? (
          <p className="mt-2 flex items-center gap-2 text-ink-2">
            <Icon name="check" size={18} className="shrink-0 text-success" />
            {t.allGood}
          </p>
        ) : (
          <ul className="mt-2 flex flex-col gap-2">
            {todo.map((line) => (
              <li key={line} className="flex gap-2 text-ink-2">
                <Icon name="info" size={18} className="mt-0.5 shrink-0 text-warm" />
                {line}
              </li>
            ))}
          </ul>
        )}
      </Panel>
      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        {o && (
          <Figure
            to="/admin/people"
            label={t.peopleCount}
            value={count(o.people)}
            note={fmt(t.peopleSeen, { seen: count(o.seenThisWeek), joined: count(o.joinedThisWeek) })}
          />
        )}
        {s && (
          <Figure
            to="/admin/sources"
            label={t.jobsCount}
            value={count(s.openJobs)}
            note={fmt(t.jobsNew, { n: count(s.newToday) })}
          />
        )}
        <Figure
          to="/admin/sources"
          label={t.sourcesOn}
          value={count(on)}
          note={fmt(t.sourcesOf, { total: count(listed.length) })}
        />
        {o && (
          <Figure
            to="/admin/invites"
            label={t.invitesCount}
            value={count(o.openInvites)}
            note={t.invitesMake}
          />
        )}
      </div>
      {o ? (
        <Panel aria-labelledby="admin-database" className="p-5 md:p-6">
          <div className="flex flex-wrap items-baseline justify-between gap-2">
            <h2 id="admin-database" className="text-xl font-semibold">
              {t.database}
            </h2>
            <p className="text-ink-2 figure">
              {fmt(t.databaseOf, { used: mb(o.databaseBytes), limit: mb(o.databaseLimitBytes) })}
            </p>
          </div>
          <div
            className="mt-3 h-2 rounded-full bg-raised"
            role="meter"
            aria-label={t.databaseLabel}
            aria-valuemin={0}
            aria-valuemax={100}
            aria-valuenow={percentFull(o)}
          >
            <div className="h-full rounded-full bg-accent" style={{ width: `${String(percentFull(o))}%` }} />
          </div>
          <dl className="mt-5 grid gap-4 text-sm sm:grid-cols-2">
            {s?.lastRefreshAt && (
              <div>
                <dt className="text-ink-3">{t.refreshed}</dt>
                <dd>{formatAgeSince(s.lastRefreshAt)}</dd>
              </div>
            )}
            <div>
              <dt className="text-ink-3">{t.serverStarted}</dt>
              <dd>{formatAgeSince(o.serverStartedAt)}</dd>
            </div>
          </dl>
        </Panel>
      ) : (
        <p className="text-sm text-ink-3">{t.needsNewServer}</p>
      )}
    </>
  );
}

function Figure({ to, label, value, note }: { to: string; label: string; value: string; note: ReactNode }) {
  return (
    <Link
      to={to}
      className="flex min-w-0 flex-col rounded-lg border border-line bg-surface p-4 shadow-[var(--edge)] hover:border-line-strong"
    >
      <span className="text-sm text-ink-2">{label}</span>
      <span className="mt-1 font-display text-2xl font-semibold figure">{value}</span>
      <span className="mt-1 text-sm text-ink-3">{note}</span>
    </Link>
  );
}
