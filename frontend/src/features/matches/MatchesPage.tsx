import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useLocation } from 'react-router';
import { FIT_LEVELS } from '@/api/common';
import { MATCH_SORTS, matchingApi, type MatchSort } from '@/api/matching';
import { qk } from '@/api/queryKeys';
import { tailoringApi } from '@/api/tailoring';
import { bandColor, fitColor } from '@/components/domain/bands';
import { KeptNote } from '@/components/domain/KeptNote';
import { Button } from '@/components/ui/Button';
import { ExpandingSearch } from '@/components/ui/Craft';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Select } from '@/components/ui/Field';
import { Icon } from '@/components/ui/Icon';
import { Page } from '@/components/ui/Page';
import { PullIndicator } from '@/components/ui/PullIndicator';
import { Dialog } from '@/components/ui/Dialog';
import { SkeletonList } from '@/components/ui/Skeleton';
import { Tabs } from '@/components/ui/Tabs';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { useMediaQuery } from '@/lib/useMediaQuery';
import { useVelocityTilt } from '@/lib/motion';
import { usePullToRefresh } from '@/lib/usePullToRefresh';
import { ActiveFilters } from './ActiveFilters';
import { FilterPanel } from './FilterPanel';
import { activeCount, PRESETS, presetOn, useMatchFilters, type BandView } from './filters';
import { wanted } from './hiddenCompanies';
import { MatchRow } from './MatchRow';
import { SavedFilterChips } from './SavedFilterChips';
import { SwipeCard } from './SwipeCard';
import { useListKeys } from './useListKeys';
import { useMatchActions } from './useMatchActions';
import { rememberJobs } from '@/features/posting/trail';
import { AskForCv } from '@/features/ai/AskForCv';
import { useProfile } from './useProfile';

const t = en.matches;

function viewName(view: BandView): string {
  if (view === 'ALL') return '';
  if (view === 'SAVED') return t.savedTab;
  if (view === 'HIDDEN') return t.hidden;
  return view === 'DEADLINE' ? en.bands.DEADLINE : en.fitLevels[view];
}

const SWIPE_TIP_KEY = 'jobradar.swipe-tip-seen';

/** The one-time "swipe right to save" tip, gone for good once dismissed or once a swipe is used. */
function useSwipeTip(): [boolean, (show: boolean) => void] {
  const [show, setShow] = useState(() => {
    try {
      return localStorage.getItem(SWIPE_TIP_KEY) !== '1';
    } catch {
      return false;
    }
  });
  const update = useCallback((next: boolean) => {
    setShow(next);
    if (!next) {
      try {
        localStorage.setItem(SWIPE_TIP_KEY, '1');
      } catch {
        // Private mode can refuse storage; the tip just comes back next visit.
      }
    }
  }, []);
  return [show, update];
}

export function MatchesPage() {
  const { filters, params, set, setSort, clear, view, bandChosen } = useMatchFilters();
  const profile = useProfile();
  const stats = useQuery({ queryKey: qk.matches.stats, queryFn: ({ signal }) => matchingApi.stats(signal) });
  const facets = useQuery({
    queryKey: qk.matches.facets,
    queryFn: ({ signal }) => matchingApi.facets(signal),
    // The filter counts move with the hourly update; saving or hiding a job refreshes them anyway.
    staleTime: 5 * 60_000,
  });
  const active = activeCount(params);
  // Below the wide layout the filters live in a bottom sheet, so the list comes first.
  const wide = useMediaQuery('(min-width: 64rem)');
  const [sheetOpen, setSheetOpen] = useState(false);
  const closeSheet = useCallback(() => {
    setSheetOpen(false);
  }, []);
  const actions = useMatchActions();
  const [swipeTip, setSwipeTip] = useSwipeTip();
  // Swiping only exists for a finger, so only a touch screen gets the tip.
  const touch = useMediaQuery('(hover: none) and (pointer: coarse)');

  // Opening the page with no tab picked: start on the best fit level that has matches, not on an
  // empty Top. A server without fit levels sends no counts for them, so the list opens on All.
  const perFit = stats.data?.perFit;
  const statsLoaded = stats.data !== undefined;
  useEffect(() => {
    if (bandChosen || !statsLoaded || (perFit?.TOP ?? 0) > 0) return;
    const first = perFit ? FIT_LEVELS.find((l) => (perFit[l] ?? 0) > 0) : undefined;
    set({ band: first ?? 'ALL' });
    // `set` changes with every render; the tab only needs choosing once the counts arrive.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [bandChosen, statsLoaded, perFit]);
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
    staleTime: 5 * 60_000,
  });
  const ready = useMemo(
    () => new Set(versions.data?.items.filter((v) => v.status === 'READY').map((v) => v.postingId)),
    [versions.data],
  );
  const excluded = profile.data?.preferences.excludeKeywords;
  const items = useMemo(
    () =>
      list.data?.pages
        .flatMap((p) => p.items)
        .filter(wanted(excluded, { handledToo: view === 'ALL', hiddenOnly: view === 'HIDDEN' })) ?? [],
    [list.data, excluded, view],
  );
  const filtered = active > 0;
  const tab = view === 'HIDDEN' ? 'ALL' : view;
  // A server that counts saved jobs can also sort and list the hidden ones.
  const sortable = stats.data?.saved !== undefined;
  const sort = filters.sort ?? 'BEST';
  const hidden = stats.data?.hidden ?? 0;
  useListKeys();
  const location = useLocation();
  const path = location.pathname + location.search;
  useEffect(() => {
    rememberJobs(
      path,
      items.map((m) => m.postingId),
    );
  }, [path, items]);
  // The button that closes the filters says what they leave, so nobody closes them onto an empty list.
  const found = list.isPlaceholderData || list.isPending ? null : items.length;
  const showResults =
    found === null
      ? t.showResults
      : found === 0
        ? t.noResults
        : found === 1 && !list.hasNextPage
          ? t.showResultsOne
          : fmt(t.showResultsCount, { n: `${found}${list.hasNextPage ? '+' : ''}` });
  const tilt = useVelocityTilt<HTMLUListElement>();
  const { refetch: refetchList } = list;
  const { refetch: refetchStats } = stats;
  const pull = usePullToRefresh(
    useCallback(() => Promise.all([refetchList(), refetchStats()]), [refetchList, refetchStats]),
    !wide,
  );

  const panel = (
    <FilterPanel
      inSheet={!wide}
      searchesAll={sortable}
      filters={filters}
      params={params}
      facets={facets.data}
      tracks={profile.data?.tracks}
      set={set}
      clear={clear}
      active={active}
    />
  );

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
      <AskForCv />
      <Tabs
        idPrefix="bands"
        label={t.title}
        // The hidden jobs are a side room of All, not a tab of their own.
        value={tab}
        onChange={(band: BandView) => {
          set({ band });
        }}
        tabs={[
          ...FIT_LEVELS.map((l) => ({
            id: l,
            label: (
              <>
                {en.fitShort[l]}
                <span className="whitespace-pre max-xl:sr-only">{en.fitTail}</span>
              </>
            ),
            count: stats.data?.perFit?.[l],
            mark: fitColor[l],
          })),
          {
            id: 'DEADLINE',
            label: (
              <>
                {en.closingShort}
                <span className="whitespace-pre max-xl:sr-only">{en.closingTail}</span>
              </>
            ),
            count: stats.data?.perBand.DEADLINE,
            mark: bandColor.DEADLINE,
          },
          { id: 'SAVED', label: t.savedTab, count: stats.data?.saved },
          { id: 'ALL', label: t.allBands, count: stats.data?.total },
        ]}
      />

      <PullIndicator pull={pull} />
      <div className="grid gap-6 lg:grid-cols-[17rem_1fr]">
        {wide ? (
          // The column scrolls on its own beside the list, so the filters are in reach at any depth of it.
          <div className="scrollbar-none sticky top-20 max-h-[calc(100dvh-6rem)] self-start overflow-y-auto pb-4">
            {panel}
          </div>
        ) : (
          <div className="flex flex-col gap-3">
            {/* On phones search gets its own control, and the quick filters ride in a sideways
                strip of chips, as job apps do; the full set opens in a bottom sheet. */}
            <ExpandingSearch
              alwaysOpen
              label={t.search}
              placeholder={sortable ? t.searchAllShort : t.searchShort}
              value={filters.q ?? ''}
              onCommit={(q) => {
                set({ q: q.trim() || undefined });
              }}
            />
            <div
              role="group"
              aria-label={t.quickFilters}
              data-no-pull
              className="scrollbar-none chip-strip -mx-4 flex gap-2 overflow-x-auto px-4 pb-1"
            >
              <button
                type="button"
                aria-haspopup="dialog"
                onClick={() => {
                  setSheetOpen(true);
                }}
                className={cn(
                  'press inline-flex min-h-10 shrink-0 items-center gap-1.5 rounded-full border px-3.5 text-sm font-medium',
                  active ? 'border-accent bg-accent-soft text-ink' : 'border-line-strong text-ink',
                )}
              >
                <Icon name="filter" size={16} />
                {active ? fmt(t.showFiltersCount, { n: active }) : t.showFilters}
              </button>
              <SavedFilterChips params={params} set={set} className="min-h-10" />
              {PRESETS.map((p) => {
                const on = presetOn(params, p.patch);
                return (
                  <button
                    key={p.id}
                    type="button"
                    aria-pressed={on}
                    onClick={() => {
                      const off = Object.fromEntries(Object.keys(p.patch).map((k) => [k, undefined]));
                      set(on ? off : { ...p.patch, band: 'ALL' });
                    }}
                    className={cn(
                      'press inline-flex min-h-10 shrink-0 items-center gap-1 rounded-full border px-3.5 text-sm',
                      on ? 'border-accent bg-accent-soft text-ink' : 'border-line-strong text-ink-2',
                    )}
                  >
                    {on && <Icon name="check" size={14} />}
                    {t.presetChips[p.id]}
                  </button>
                );
              })}
            </div>
            <Dialog
              open={sheetOpen}
              onClose={closeSheet}
              title={t.filtersTitle}
              footer={
                <Button variant="primary" className="w-full" onClick={closeSheet}>
                  {showResults}
                </Button>
              }
            >
              {panel}
            </Dialog>
          </div>
        )}

        <div id="bands-panel" role="tabpanel" aria-labelledby={`bands-tab-${tab}`} className="min-w-0">
          {/* The cards' titles are third-level headings; this is the one between them and the page's. */}
          <h2 className="sr-only">{view === 'ALL' ? t.allBands : viewName(view)}</h2>
          <ActiveFilters
            params={params}
            filters={filters}
            tracks={profile.data?.tracks}
            set={set}
            clear={clear}
          />
          <div className="mb-3 flex items-center justify-between gap-3">
            <p className="min-w-0 text-sm text-ink-3">{en.fitHints[view]}</p>
            {view === 'HIDDEN' ? (
              <Button size="sm" variant="ghost" className="shrink-0" onClick={() => set({ band: 'ALL' })}>
                {t.hiddenBack}
              </Button>
            ) : (
              sortable && (
                <div className="w-40 shrink-0">
                  <Select
                    aria-label={t.sortBy}
                    value={sort}
                    onChange={(e) => {
                      setSort(e.target.value as MatchSort);
                    }}
                    className="h-9 pointer-coarse:h-11"
                  >
                    {MATCH_SORTS.map((s) => (
                      <option key={s} value={s}>
                        {t.sorts[s]}
                      </option>
                    ))}
                  </Select>
                </div>
              )
            )}
          </div>
          <KeptNote query={list} />
          {list.isPending ? (
            <SkeletonList />
          ) : list.isError && !list.data ? (
            <ErrorState error={list.error} onRetry={() => void list.refetch()} />
          ) : items.length === 0 ? (
            view === 'SAVED' && !filtered ? (
              <EmptyState
                icon="bookmark"
                body={t.emptySaved}
                action={
                  <Button
                    size="sm"
                    variant="primary"
                    onClick={() => {
                      set({ band: 'TOP' });
                    }}
                  >
                    {t.browseMatches}
                  </Button>
                }
              />
            ) : (
              <EmptyState
                icon="list"
                body={
                  filtered
                    ? t.emptyFiltered
                    : view === 'HIDDEN'
                      ? t.emptyHidden
                      : sort === 'CLOSING'
                        ? t.emptyClosing
                        : fmt(t.emptyBand, { band: viewName(view).toLowerCase() })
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
            )
          ) : (
            <div className="handoff flex flex-col gap-3">
              {swipeTip && touch && (
                <div className="flex items-center justify-between gap-3 rounded-md border border-line bg-raised px-4 py-2 text-sm text-ink-2">
                  <span>{t.swipeHint}</span>
                  <button
                    type="button"
                    onClick={() => {
                      setSwipeTip(false);
                    }}
                    className="press -my-1 inline-flex min-h-10 shrink-0 items-center rounded-sm px-2 font-medium text-accent-strong"
                  >
                    {t.gotIt}
                  </button>
                </div>
              )}
              <ul ref={tilt} data-job-list className="tilt-list flex flex-col gap-3">
                {items.map((m) => (
                  <li
                    key={m.postingId}
                    data-job={m.postingId}
                    className="overflow-hidden rounded-lg border border-line bg-surface shadow-[var(--edge)]"
                  >
                    <SwipeCard
                      saveLabel={m.feedback === 'SAVED' ? t.swipeUnsave : t.swipeSave}
                      hideLabel={m.feedback === 'HIDDEN' ? t.putBack : t.swipeHide}
                      onSave={() => {
                        actions.toggleSave(m);
                        setSwipeTip(false);
                      }}
                      onHide={() => {
                        if (m.feedback === 'HIDDEN') actions.putBack(m);
                        else actions.hide(m);
                        setSwipeTip(false);
                      }}
                    >
                      <MatchRow
                        match={m}
                        cvReady={ready.has(m.postingId)}
                        onSave={actions.toggleSave}
                        onHide={actions.hide}
                        onPutBack={actions.putBack}
                      />
                    </SwipeCard>
                  </li>
                ))}
              </ul>
              <div ref={sentinel} className="flex justify-center p-3">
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
            </div>
          )}
          {view === 'ALL' && hidden > 0 && (
            <Button size="sm" variant="ghost" icon="eyeOff" onClick={() => set({ band: 'HIDDEN' })}>
              {fmt(t.hiddenLink, { n: hidden })}
            </Button>
          )}
        </div>
      </div>
    </Page>
  );
}
