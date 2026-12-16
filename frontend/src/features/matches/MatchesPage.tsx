import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { useEffect, useMemo, useRef } from 'react';
import { useSearchParams } from 'react-router';
import { BANDS, bandSchema, type Band } from '@/api/common';
import { matchingApi, type MatchFilters } from '@/api/matching';
import { qk } from '@/api/queryKeys';
import { tailoringApi } from '@/api/tailoring';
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

/** Filters live in the URL so a filtered list can be bookmarked and the back button works. */
function useFilters() {
  const [params, setParams] = useSearchParams();
  const chosen = bandSchema.safeParse(params.get('band')).data;
  const band: Band = chosen ?? 'HOT';
  const filters: MatchFilters = {
    band,
    trackId: params.get('track') ?? undefined,
  };
  const set = (patch: Record<string, string | undefined>) => {
    const next = new URLSearchParams(params);
    for (const [k, v] of Object.entries(patch)) {
      if (v) next.set(k, v);
      else next.delete(k);
    }
    setParams(next, { replace: true });
  };
  return { filters, set, bandChosen: chosen !== undefined };
}

export function MatchesPage() {
  const { filters, set, bandChosen } = useFilters();
  const profile = useProfile();
  const stats = useQuery({ queryKey: qk.matches.stats, queryFn: ({ signal }) => matchingApi.stats(signal) });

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
  const filtered = Boolean(filters.trackId);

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
          count: stats.data?.perBand[b],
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
          {filtered && (
            <Button
              size="sm"
              variant="ghost"
              onClick={() => {
                set({ track: undefined });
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
                      set({ track: undefined });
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
                    <MatchRow match={m} cvReady={ready.has(m.postingId)} />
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
