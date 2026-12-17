import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { useEffect, useMemo, useRef, useState } from 'react';
import { BANDS } from '@/api/common';
import { matchingApi } from '@/api/matching';
import { qk } from '@/api/queryKeys';
import { tailoringApi } from '@/api/tailoring';
import { bandColor } from '@/components/domain/bands';
import { Button } from '@/components/ui/Button';
import { ExpandingSearch } from '@/components/ui/Craft';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Page, Panel } from '@/components/ui/Page';
import { SkeletonList } from '@/components/ui/Skeleton';
import { Tabs } from '@/components/ui/Tabs';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { useVelocityTilt } from '@/lib/motion';
import { FilterPanel } from './FilterPanel';
import { activeCount, useMatchFilters, type BandView } from './filters';
import { MatchRow } from './MatchRow';
import { useProfile } from './useProfile';

const t = en.matches;

export function MatchesPage() {
  const { filters, params, set, clear, view, bandChosen } = useMatchFilters();
  const profile = useProfile();
  const stats = useQuery({ queryKey: qk.matches.stats, queryFn: ({ signal }) => matchingApi.stats(signal) });
  const facets = useQuery({
    queryKey: qk.matches.facets,
    queryFn: ({ signal }) => matchingApi.facets(signal),
  });
  const active = activeCount(params);
  // On small screens the panel folds away behind a button so the list comes first.
  const [panelOpen, setPanelOpen] = useState(false);

  // Opening the page with no band picked: start on the first band that has matches, not on an empty Hot.
  const perBand = stats.data?.perBand;
  useEffect(() => {
    if (bandChosen || !perBand || (perBand.HOT ?? 0) > 0) return;
    const first = BANDS.find((b) => (perBand[b] ?? 0) > 0);
    if (first) set({ band: first });
    // `set` changes with every render; the band only needs choosing once the counts arrive.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [bandChosen, perBand]);
  const list = useInfiniteQuery({
    queryKey: qk.matches.list(filters),
    queryFn: ({ pageParam, signal }) => matchingApi.list(filters, pageParam, signal),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.nextCursor ?? undefined,
  });
  // "CV ready" comes from the tailored CVs, since a match row does not carry it.
  const versions = useQuery({
    queryKey: qk.cv.list(),
    queryFn: ({ signal }) => tailoringApi.list({ limit: 100 }, signal),
  });
  const ready = useMemo(
    () => new Set(versions.data?.items.filter((v) => v.status === 'READY').map((v) => v.postingId)),
    [versions.data],
  );
  const items = useMemo(() => list.data?.pages.flatMap((p) => p.items) ?? [], [list.data]);
  const filtered = active > 0;
  const tilt = useVelocityTilt<HTMLUListElement>();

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
    <Page title={t.title} kicker={stats.data ? fmt(t.kicker, { n: stats.data.total }) : undefined}>
      <Tabs
        idPrefix="bands"
        label={t.title}
        value={view}
        onChange={(band: BandView) => {
          set({ band });
        }}
        tabs={[
          ...BANDS.map((b) => ({
            id: b,
            label: en.bands[b],
            count: stats.data?.perBand[b],
            mark: bandColor[b],
          })),
          { id: 'ALL', label: t.allBands, count: stats.data?.total },
        ]}
      />

      <div className="grid gap-6 lg:grid-cols-[17rem_1fr]">
        <div className="flex flex-col gap-3 lg:block">
          {/* On phones the filters fold away, so search gets its own control above the list. */}
          <ExpandingSearch
            className="lg:hidden"
            label={t.search}
            value={filters.q ?? ''}
            onCommit={(q) => {
              set({ q: q.trim() || undefined });
            }}
          />
          <Button
            className="w-full lg:hidden"
            icon="filter"
            aria-expanded={panelOpen}
            aria-controls="match-filters"
            onClick={() => {
              setPanelOpen((o) => !o);
            }}
          >
            {panelOpen ? t.hideFilters : active ? fmt(t.showFiltersCount, { n: active }) : t.showFilters}
          </Button>
          <div id="match-filters" className={cn('mt-1 lg:mt-0 lg:block', panelOpen ? 'block' : 'hidden')}>
            <FilterPanel
              filters={filters}
              params={params}
              facets={facets.data}
              tracks={profile.data?.tracks}
              set={set}
              clear={clear}
              active={active}
            />
          </div>
        </div>

        <div id="bands-panel" role="tabpanel" aria-labelledby={`bands-tab-${view}`} className="min-w-0">
          <p className="mb-3 text-sm text-ink-3">{en.bandHints[view]}</p>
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
                  : fmt(t.emptyBand, { band: (view === 'ALL' ? '' : en.bands[view]).toLowerCase() })
              }
              action={
                filtered ? (
                  <div className="flex flex-wrap justify-center gap-2">
                    {view !== 'ALL' && (
                      <Button
                        size="sm"
                        variant="primary"
                        onClick={() => {
                          set({ band: 'ALL' });
                        }}
                      >
                        {t.lookEverywhere}
                      </Button>
                    )}
                    <Button size="sm" onClick={clear}>
                      {t.clearFilters}
                    </Button>
                  </div>
                ) : undefined
              }
            />
          ) : (
            <Panel as="div" className="handoff">
              <ul ref={tilt} className="tilt-list divide-y divide-line">
                {items.map((m) => (
                  <li key={m.postingId}>
                    <MatchRow match={m} cvReady={ready.has(m.postingId)} showBand={view === 'ALL'} />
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
