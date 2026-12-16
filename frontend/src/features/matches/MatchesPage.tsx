import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { useEffect, useMemo, useRef } from 'react';
import { useSearchParams } from 'react-router';
import { BANDS, REMOTE_POLICIES, bandSchema, remotePolicySchema, type Band } from '@/api/common';
import { matchingApi, type MatchFilters } from '@/api/matching';
import { qk } from '@/api/queryKeys';
import { bandColor } from '@/components/domain/bands';
import { Button } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Field, Select } from '@/components/ui/Field';
import { Page, Panel } from '@/components/ui/Page';
import { SkeletonList } from '@/components/ui/Skeleton';
import { Tabs } from '@/components/ui/Tabs';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { MatchRow } from './MatchRow';
import { useProfile } from './useProfile';

const t = en.matches;
const MIN_FIT_OPTIONS = [0, 50, 60, 70, 80, 90];

/** Filters live in the URL so a filtered list can be bookmarked and the back button works. */
function useFilters() {
  const [params, setParams] = useSearchParams();
  const band: Band = bandSchema.safeParse(params.get('band')).data ?? 'HOT';
  const filters: MatchFilters = {
    band,
    trackId: params.get('track') ?? undefined,
    remote: remotePolicySchema.safeParse(params.get('remote')).data,
    minFit: Number(params.get('minFit')) || undefined,
  };
  const set = (patch: Record<string, string | undefined>) => {
    const next = new URLSearchParams(params);
    for (const [k, v] of Object.entries(patch)) {
      if (v) next.set(k, v);
      else next.delete(k);
    }
    setParams(next, { replace: true });
  };
  return { filters, set };
}

export function MatchesPage() {
  const { filters, set } = useFilters();
  const profile = useProfile();
  const stats = useQuery({ queryKey: qk.matches.stats, queryFn: ({ signal }) => matchingApi.stats(signal) });
  const list = useInfiniteQuery({
    queryKey: qk.matches.list(filters),
    queryFn: ({ pageParam, signal }) => matchingApi.list(filters, pageParam, signal),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.nextCursor ?? undefined,
  });
  const items = useMemo(() => list.data?.pages.flatMap((p) => p.items) ?? [], [list.data]);
  const filtered = Boolean(filters.trackId ?? filters.remote ?? filters.minFit);

  // Infinite scroll: fetch the next page when the sentinel scrolls into view.
  const sentinel = useRef<HTMLDivElement>(null);
  const { hasNextPage, isFetchingNextPage, fetchNextPage } = list;
  useEffect(() => {
    const el = sentinel.current;
    if (!el || !hasNextPage || typeof IntersectionObserver === 'undefined') return;
    const io = new IntersectionObserver(
      ([entry]) => {
        if (entry?.isIntersecting && !isFetchingNextPage) void fetchNextPage();
      },
      { rootMargin: '400px' },
    );
    io.observe(el);
    return () => {
      io.disconnect();
    };
  }, [hasNextPage, isFetchingNextPage, fetchNextPage]);

  return (
    <Page title={t.title}>
      <Tabs
        idPrefix="bands"
        label={t.title}
        value={filters.band ?? 'HOT'}
        onChange={(band) => {
          set({ band });
        }}
        tabs={BANDS.map((b) => ({
          id: b,
          label: en.bands[b],
          count: stats.data?.total[b],
          mark: bandColor[b],
        }))}
      />

      <div className="grid gap-6 lg:grid-cols-[14rem_1fr]">
        <form aria-label={t.filters} className="flex flex-col gap-4" onSubmit={(e) => e.preventDefault()}>
          <Field label={t.track}>
            <Select
              value={filters.trackId ?? ''}
              onChange={(e) => {
                set({ track: e.target.value || undefined });
              }}
            >
              <option value="">{t.anyTrack}</option>
              {profile.data?.tracks.map((tr) => (
                <option key={tr.id} value={tr.id}>
                  {tr.name}
                </option>
              ))}
            </Select>
          </Field>
          <Field label={t.remote}>
            <Select
              value={filters.remote ?? ''}
              onChange={(e) => {
                set({ remote: e.target.value || undefined });
              }}
            >
              <option value="">{t.anyRemote}</option>
              {REMOTE_POLICIES.map((r) => (
                <option key={r} value={r}>
                  {en.remote[r]}
                </option>
              ))}
            </Select>
          </Field>
          <Field label={t.minFit}>
            <Select
              value={String(filters.minFit ?? 0)}
              onChange={(e) => {
                set({ minFit: e.target.value === '0' ? undefined : e.target.value });
              }}
            >
              {MIN_FIT_OPTIONS.map((n) => (
                <option key={n} value={n}>
                  {n === 0 ? t.anyRemote : `${n}+`}
                </option>
              ))}
            </Select>
          </Field>
          {filtered && (
            <Button
              size="sm"
              variant="ghost"
              onClick={() => {
                set({ track: undefined, remote: undefined, minFit: undefined });
              }}
            >
              {t.clearFilters}
            </Button>
          )}
        </form>

        <div
          id="bands-panel"
          role="tabpanel"
          aria-labelledby={`bands-tab-${filters.band ?? 'HOT'}`}
          className="min-w-0"
        >
          <p className="mb-3 text-sm text-ink-3">{en.bandHints[filters.band ?? 'HOT']}</p>
          {list.isPending ? (
            <SkeletonList />
          ) : list.isError ? (
            <ErrorState error={list.error} onRetry={() => void list.refetch()} />
          ) : items.length === 0 ? (
            <EmptyState
              icon="list"
              body={
                filtered
                  ? t.emptyFiltered
                  : fmt(t.emptyBand, { band: en.bands[filters.band ?? 'HOT'].toLowerCase() })
              }
              action={
                filtered ? (
                  <Button
                    size="sm"
                    onClick={() => {
                      set({ track: undefined, remote: undefined, minFit: undefined });
                    }}
                  >
                    {t.clearFilters}
                  </Button>
                ) : undefined
              }
            />
          ) : (
            <Panel as="div">
              <ul className="divide-y divide-line">
                {items.map((m) => (
                  <li key={m.postingId}>
                    <MatchRow match={m} />
                  </li>
                ))}
              </ul>
              <div ref={sentinel} className="flex justify-center border-t border-line p-3">
                {hasNextPage ? (
                  <Button
                    size="sm"
                    variant="ghost"
                    loading={isFetchingNextPage}
                    onClick={() => void fetchNextPage()}
                  >
                    {en.app.loadMore}
                  </Button>
                ) : (
                  <span className="text-sm text-ink-3">{t.endOfList}</span>
                )}
              </div>
            </Panel>
          )}
        </div>
      </div>
    </Page>
  );
}
