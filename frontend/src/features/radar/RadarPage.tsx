import { useQuery } from '@tanstack/react-query';
import { useMemo } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { BANDS } from '@/api/common';
import { matchingApi } from '@/api/matching';
import { qk } from '@/api/queryKeys';
import { BandMark } from '@/components/domain/BandMark';
import { bandColor } from '@/components/domain/bands';
import { FitScore } from '@/components/domain/FitScore';
import { ButtonLink } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Page, Panel } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { useProfile } from '@/features/matches/useProfile';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { formatAge, formatAgeSince } from '@/lib/time';
import { DEFAULT_MAX_AGE_MINUTES } from './geometry';
import { Radar } from './Radar';

const t = en.radar;

export function RadarPage() {
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const trackId = params.get('track') ?? undefined;
  const profile = useProfile();
  const tracks = useMemo(() => profile.data?.tracks ?? [], [profile.data]);
  const trackIds = useMemo(() => tracks.map((tr) => tr.id), [tracks]);
  const maxAge = (profile.data?.preferences?.maxPostingAgeDays ?? 21) * 1440 || DEFAULT_MAX_AGE_MINUTES;

  const radar = useQuery({
    queryKey: qk.matches.radar(trackId),
    queryFn: ({ signal }) => matchingApi.list({ trackId, limit: 100 }, null, signal),
    refetchInterval: 60_000,
  });
  const stats = useQuery({
    queryKey: qk.matches.stats,
    queryFn: ({ signal }) => matchingApi.stats(signal),
    refetchInterval: 60_000,
  });

  const items = useMemo(() => radar.data?.items ?? [], [radar.data]);
  const hot = useMemo(
    () =>
      items
        .filter((m) => m.band === 'HOT')
        .sort((a, b) => b.priority - a.priority)
        .slice(0, 6),
    [items],
  );
  const maxToday = Math.max(1, ...BANDS.map((b) => stats.data?.today[b] ?? 0));

  return (
    <Page title={t.title} lede={t.lede} wide>
      {tracks.length > 1 && (
        <div role="group" aria-label={t.trackFilter} className="flex flex-wrap gap-2">
          {[{ id: '', name: t.allTracks }, ...tracks].map((tr) => {
            const on = (trackId ?? '') === tr.id;
            return (
              <button
                key={tr.id || 'all'}
                type="button"
                aria-pressed={on}
                onClick={() => {
                  const next = new URLSearchParams(params);
                  if (tr.id) next.set('track', tr.id);
                  else next.delete('track');
                  setParams(next, { replace: true });
                }}
                className={cn(
                  'h-9 rounded-sm border px-3 text-sm',
                  on
                    ? 'border-accent bg-accent-soft text-ink'
                    : 'border-line-strong text-ink-2 hover:text-ink',
                )}
              >
                {tr.name}
              </button>
            );
          })}
        </div>
      )}

      <div className="grid gap-8 lg:grid-cols-[minmax(0,1fr)_22rem]">
        <div className="flex flex-col items-center gap-4">
          {radar.isPending ? (
            <Skeleton className="aspect-square w-full max-w-[640px] rounded-full" />
          ) : radar.isError ? (
            <ErrorState error={radar.error} onRetry={() => void radar.refetch()} />
          ) : (
            <>
              <Radar
                className="w-full max-w-[640px]"
                matches={items}
                maxAgeMinutes={maxAge}
                trackIds={trackId ? undefined : trackIds}
                onOpen={(id) => void navigate(`/postings/${id}`)}
              />
              <ul className="flex flex-wrap justify-center gap-x-5 gap-y-1" aria-label="Legend">
                {BANDS.map((b) => (
                  <li key={b}>
                    <BandMark band={b} />
                  </li>
                ))}
              </ul>
              {items.length === 0 && (
                <EmptyState
                  icon="radar"
                  title={t.emptyTitle}
                  body={t.emptyBody}
                  action={
                    <ButtonLink to="/settings#preferences" size="sm">
                      {t.emptyAction}
                    </ButtonLink>
                  }
                  className="w-full"
                />
              )}
            </>
          )}
        </div>

        <aside className="flex flex-col gap-6">
          <Panel className="p-5">
            <div className="mb-4 flex items-baseline justify-between">
              <h2 className="text-lg font-semibold">{t.today}</h2>
              {stats.data?.lastScoredAt && (
                <span className="text-sm text-ink-3">
                  {fmt(t.lastScored, { age: formatAgeSince(stats.data.lastScoredAt) })}
                </span>
              )}
            </div>
            {stats.isPending ? (
              <div className="flex flex-col gap-3">
                {BANDS.map((b) => (
                  <Skeleton key={b} className="h-6" />
                ))}
              </div>
            ) : (
              <dl className="flex flex-col gap-3">
                {BANDS.map((b) => {
                  const n = stats.data?.today[b] ?? 0;
                  return (
                    <div
                      key={b}
                      className="grid grid-cols-[6rem_1fr_2.5rem] items-center gap-3"
                      title={en.bandHints[b]}
                    >
                      <dt>
                        <Link to={`/matches?band=${b}`} className="hover:underline">
                          <BandMark band={b} />
                        </Link>
                      </dt>
                      <div aria-hidden className="h-1.5 rounded-full bg-raised">
                        <div
                          className="h-full rounded-full"
                          style={{ width: `${(n / maxToday) * 100}%`, background: bandColor[b] }}
                        />
                      </div>
                      <dd className="text-right font-display text-lg font-semibold tabular">{n}</dd>
                    </div>
                  );
                })}
              </dl>
            )}
          </Panel>

          <Panel className="flex flex-col">
            <h2 className="px-5 pt-5 pb-3 text-lg font-semibold">{t.hotList}</h2>
            {radar.isPending ? (
              <div className="flex flex-col gap-3 px-5 pb-5">
                <Skeleton className="h-12" />
                <Skeleton className="h-12" />
              </div>
            ) : hot.length === 0 ? (
              <p className="px-5 pb-5 text-ink-2">{t.hotListEmpty}</p>
            ) : (
              <ul className="divide-y divide-line border-t border-line">
                {hot.map((m) => (
                  <li key={m.postingId}>
                    <Link
                      to={`/postings/${m.postingId}`}
                      className="flex items-center gap-3 px-5 py-3 hover:bg-raised"
                    >
                      <FitScore fit={m.fitScore} />
                      <span className="min-w-0 flex-1">
                        <span className="block truncate font-medium text-ink">{m.title}</span>
                        <span className="block truncate text-sm text-ink-2">
                          {m.companyName} <span className="text-ink-3">{formatAge(m.ageMinutes)}</span>
                        </span>
                      </span>
                    </Link>
                  </li>
                ))}
              </ul>
            )}
            <div className="border-t border-line p-3">
              <ButtonLink to="/matches?band=HOT" variant="ghost" size="sm" className="w-full">
                {t.openMatches}
              </ButtonLink>
            </div>
          </Panel>
        </aside>
      </div>
    </Page>
  );
}
