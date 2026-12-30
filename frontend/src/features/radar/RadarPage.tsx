import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { Link, useNavigate, useSearchParams, useLocation } from 'react-router';
import { FIT_LEVELS, type FitLevel, labelOf } from '@/api/common';
import { ingestionApi, sourceListSchema } from '@/api/ingestion';
import { levelOf, matchesPage, matchingApi, matchStatsSchema, type MatchSummary } from '@/api/matching';
import { FRESH_MS, fromOpening, matchesFromOpening, radarDays } from '@/api/opening';
import { qk } from '@/api/queryKeys';
import { fitColor, isNewJob } from '@/components/domain/bands';
import { FitMark } from '@/components/domain/FitMark';
import { KeptNote } from '@/components/domain/KeptNote';
import { Button, ButtonLink, IconButton } from '@/components/ui/Button';
import { GlidePills } from '@/components/ui/Craft';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Icon } from '@/components/ui/Icon';
import { Joined } from '@/components/ui/Joined';
import { Page, Panel } from '@/components/ui/Page';
import { PullIndicator } from '@/components/ui/PullIndicator';
import { Skeleton } from '@/components/ui/Skeleton';
import { wanted } from '@/features/matches/hiddenCompanies';
import { rememberJobs } from '@/features/posting/trail';
import { MatchRow } from '@/features/matches/MatchRow';
import { useMatchActions } from '@/features/matches/useMatchActions';
import { useProfile } from '@/features/matches/useProfile';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { keptState } from '@/lib/kept';
import { useLastVisit } from '@/lib/motion';
import { useMediaQuery, usePrefersReducedMotion } from '@/lib/useMediaQuery';
import { usePullToRefresh } from '@/lib/usePullToRefresh';
import { formatAge, formatAgeSince, formatDate } from '@/lib/time';
import { DEFAULT_MAX_AGE_MINUTES, fitWindow, topForScope } from './geometry';
import { Radar } from './Radar';
import { editionOf } from './edition';

const t = en.radar;
const DAY_MINUTES = 24 * 60;
const WEEK_MINUTES = 7 * DAY_MINUTES;
/** Rows in each list under the scope before "See all". */
const LIST_SIZE = 3;
/** Cards in the top picks row. */
const PICKS_SIZE = 8;

type LevelFilter = 'ALL' | FitLevel;

/** Best first: fit, then freshness. Unscored jobs go last. */
const byFit = (a: MatchSummary, b: MatchSummary) =>
  (b.fitScore ?? -1) - (a.fitScore ?? -1) || a.ageMinutes - b.ageMinutes;

const windowLabel = (minutes: number) =>
  minutes <= DAY_MINUTES * 1.05
    ? t.windowDay
    : fmt(t.windowDays, { n: Math.max(2, Math.round(minutes / DAY_MINUTES)) });

/** New matches arrive about once an hour, so asking every minute mostly fetched the same list again. */
const REFRESH_EVERY = FRESH_MS.matches;

/** A new account's jobs are still being scored for this long after its setup. */
const FIRST_SCORING_MS = 10 * 60_000;
const LOOK_AGAIN_MS = { empty: 10_000, filling: 30_000 };

const justSetUp = (completedAt: string | null | undefined) =>
  Boolean(completedAt) && Date.now() - Date.parse(completedAt ?? '') < FIRST_SCORING_MS;

/**
 * Today at a glance. Three numbers you can tap, the radar (newer is closer to the middle, colour
 * is the fit) with the picked job under it, a row of top picks and two short lists: what just came
 * in and what closes soon. Everything leads to the full lists on Matches.
 */

export function RadarPage() {
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const trackId = params.get('track') ?? undefined;
  const profile = useProfile();
  const tracks = useMemo(() => profile.data?.tracks ?? [], [profile.data]);
  const maxAgeDays = radarDays(profile.data);
  const maxAge = maxAgeDays * DAY_MINUTES || DEFAULT_MAX_AGE_MINUTES;
  const queryClient = useQueryClient();
  const actions = useMatchActions();
  const setUpAt = profile.data?.preferences.onboardingCompletedAt;
  /** Every few minutes, or sooner while a new account waits for its first jobs. */
  const lookAgain = (jobs: number | undefined) =>
    !justSetUp(setUpAt) ? REFRESH_EVERY : jobs ? LOOK_AGAIN_MS.filling : LOOK_AGAIN_MS.empty;

  // Ask only for jobs inside the user's age limit. The list is ranked by fit, so without this the
  // 100 best could all be older postings and the radar would show one or two dots.
  const radarKey = [...qk.matches.radar(trackId), maxAgeDays];
  const radar = useQuery({
    queryKey: radarKey,
    queryFn: ({ signal }) => {
      const ask = () => matchingApi.list({ trackId, limit: 100, postedWithinDays: maxAgeDays }, null, signal);
      return trackId
        ? ask()
        : matchesFromOpening(queryClient, 'matches', radarKey, maxAgeDays, matchesPage, ask);
    },
    enabled: !profile.isLoading,
    refetchInterval: (query) => lookAgain(query.state.data?.items.length),
    staleTime: REFRESH_EVERY,
  });
  const stats = useQuery({
    queryKey: qk.matches.stats,
    queryFn: ({ signal }) =>
      matchesFromOpening(queryClient, 'stats', qk.matches.stats, maxAgeDays, matchStatsSchema, () =>
        matchingApi.stats(signal),
      ),
    refetchInterval: (query) => lookAgain(query.state.data?.total),
    staleTime: REFRESH_EVERY,
  });
  const sources = useQuery({
    queryKey: qk.sources,
    queryFn: ({ signal }) => fromOpening('sources', sourceListSchema, () => ingestionApi.sources(signal)),
    // Only says when the sources last ran, which is once an hour.
    staleTime: FRESH_MS.sources,
  });

  const { refetch: refetchRadar } = radar;
  const { refetch: refetchStats } = stats;
  const pull = usePullToRefresh(
    useCallback(() => Promise.all([refetchRadar(), refetchStats()]), [refetchRadar, refetchStats]),
    !useMediaQuery('(min-width: 48rem)'),
  );

  /** Every job the radar can show: not hidden or skipped, inside the user's own age limit. */
  const excluded = profile.data?.preferences.excludeKeywords;
  const all = useMemo(() => {
    const keep = wanted(excluded);
    return (radar.data?.items ?? []).filter((m) => keep(m) && m.ageMinutes <= maxAge);
  }, [radar.data, maxAge, excluded]);
  const [level, setLevel] = useState<LevelFilter>('ALL');
  const perLevel = useMemo(() => {
    const out: Record<FitLevel, number> = { TOP: 0, GOOD: 0, POSSIBLE: 0 };
    for (const m of all) out[levelOf(m)]++;
    return out;
  }, [all]);
  const inLevel = useMemo(
    () => (level === 'ALL' ? all : all.filter((m) => levelOf(m) === level)),
    [all, level],
  );
  // Only the best few get a dot, so a busy day never turns the scope into a smear; the rest wait in Matches.
  const onScope = useMemo(() => topForScope(inLevel), [inLevel]);
  const offScope = inLevel.length - onScope.length;
  const scopeWindow = useMemo(() => fitWindow(onScope, maxAge), [onScope, maxAge]);

  // The picked job: whatever the user tapped, else the best fit on the scope. Arrows step by fit.
  const ranked = useMemo(() => [...onScope].sort(byFit), [onScope]);
  const [picked, setPicked] = useState<string | null>(null);
  const pickedIndex = Math.max(
    0,
    ranked.findIndex((m) => m.postingId === picked),
  );
  const selected = ranked[pickedIndex] ?? null;
  const step = (by: number) => {
    if (ranked.length === 0) return;
    const next = ranked[(pickedIndex + by + ranked.length) % ranked.length];
    if (next) setPicked(next.postingId);
  };

  const feed = useMemo(() => {
    // The best few already have a card under the radar: the picks go on from there instead of repeating them.
    const onRadar = new Set(topForScope(all).map((m) => m.postingId));
    const picks = all
      .filter((m) => !onRadar.has(m.postingId))
      .filter((m) => m.ageMinutes <= WEEK_MINUTES && levelOf(m) !== 'POSSIBLE')
      .sort(byFit)
      .slice(0, PICKS_SIZE);
    const shown = new Set([...onRadar, ...picks.map((m) => m.postingId)]);
    const fresh = all
      .filter((m) => !shown.has(m.postingId))
      .sort((a, b) => a.ageMinutes - b.ageMinutes)
      .slice(0, LIST_SIZE);
    const now = Date.now();
    const closing = all
      .filter((m) => m.deadline && Date.parse(m.deadline) > now)
      .sort((a, b) => Date.parse(a.deadline ?? '') - Date.parse(b.deadline ?? ''))
      .slice(0, LIST_SIZE);
    return { picks, fresh, closing };
  }, [all]);

  // "Next job" on a job's page goes on in the order of this page.
  const location = useLocation();
  const path = location.pathname + location.search;
  useEffect(() => {
    rememberJobs(
      path,
      [...ranked, ...feed.picks, ...feed.fresh, ...feed.closing].map((m) => m.postingId),
    );
  }, [path, ranked, feed]);

  // An empty radar has to say why: an old list, a server that does not answer, or every job dealt with.
  const kept = keptState(radar);
  const keptFrom = formatAgeSince(new Date(radar.dataUpdatedAt).toISOString());
  const hiddenJobs = stats.data?.hidden ?? 0;
  const wentThrough = all.length === 0 && (hiddenJobs > 0 || (radar.data?.items.length ?? 0) > 0);

  const today = useMemo(() => all.filter((m) => isNewJob(m.ageMinutes)).length, [all]);
  const best = useMemo(() => [...all].sort(byFit)[0] ?? null, [all]);

  // "3 new since you last looked", or the best fit right now when nothing is new.
  const lastVisit = useLastVisit('radar');
  const lede = useMemo(() => {
    if (!radar.data) return t.lede;
    if (all.length === 0) {
      if (kept !== 'current') return kept === 'asking' ? t.keptLede : t.silentLede;
      if (justSetUp(setUpAt)) return t.firstLede;
      return wentThrough ? t.doneLede : t.quiet;
    }
    if (lastVisit === null) return fmt(t.sinceFirst, { n: all.length });
    const now = Date.now();
    const fresh = all.filter((m) => now - m.ageMinutes * 60_000 > lastVisit).length;
    const ago = formatAgeSince(new Date(lastVisit).toISOString());
    if (fresh > 0) return fmt(fresh === 1 ? t.sinceLastOne : t.sinceLast, { n: fresh, ago });
    return best
      ? fmt(t.sinceLastBest, { title: best.title, company: best.companyName ?? '' })
      : t.sinceLastNone;
  }, [lastVisit, all, radar.data, best, setUpAt, kept, wentThrough]);

  // When the sources last ran, so a quiet radar reads as "checked, nothing new" and not as broken.
  const sweep = useMemo(() => {
    const list = sources.data ?? [];
    const runs = list.filter((s) => s.enabled && s.lastRunAt).map((s) => Date.parse(s.lastRunAt ?? ''));
    if (runs.length === 0) return null;
    const answering = list.filter((s) => s.health === 'OK' || s.health === 'PARTIAL').length;
    return { at: new Date(Math.max(...runs)).toISOString(), answering };
  }, [sources.data]);

  const levelOptions: { id: LevelFilter; name: string }[] = [
    { id: 'ALL', name: fmt(t.filterAll, { n: all.length }) },
    ...FIT_LEVELS.filter((l) => perLevel[l] > 0 || l === level).map((l) => ({
      id: l,
      name: fmt(t.filterLevel, { level: en.fitShort[l], n: perLevel[l] }),
    })),
  ];

  return (
    <Page
      title={t.title}
      kicker={t.kicker[editionOf(new Date().getHours())]}
      lede={<span className="mask-reveal inline-block">{lede}</span>}
      wide
    >
      <PullIndicator pull={pull} />
      {all.length > 0 && <KeptNote query={radar} />}
      {tracks.length > 1 && (
        <GlidePills
          label={t.trackFilter}
          value={trackId ?? ''}
          options={[{ id: '', name: t.allTracks }, ...tracks.map((tr) => ({ id: tr.id, name: tr.name }))]}
          onChange={(id) => {
            const next = new URLSearchParams(params);
            if (id) next.set('track', id);
            else next.delete('track');
            setParams(next, { replace: true, preventScrollReset: true });
            setPicked(null);
          }}
        />
      )}

      <ul className="grid grid-cols-3 gap-2 sm:gap-3" aria-label={t.statsLabel}>
        <Stat
          to="/matches?band=TOP"
          value={stats.data ? (stats.data.perFit?.TOP ?? perLevel.TOP) : null}
          label={t.statTop}
          dot={fitColor.TOP}
        />
        <Stat
          to="/matches?band=ALL&days=1"
          value={radar.data ? today : null}
          label={t.statToday}
          dot="var(--accent)"
        />
        <Stat
          to="/matches?band=DEADLINE"
          value={stats.data ? stats.data.perBand.DEADLINE : null}
          label={t.statClosing}
          dot="var(--deadline)"
        />
      </ul>

      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_19rem] xl:grid-cols-[minmax(0,1fr)_26rem] xl:gap-8">
        {/* The radar and the job picked on it. */}
        <Panel className="order-1 flex flex-col gap-4 self-start p-4 sm:p-5">
          <div className="flex items-baseline justify-between gap-3">
            <h2 className="text-lg font-semibold">{t.scopeTitle}</h2>
            {all.length > 0 && <p className="figure text-xs text-ink-3">{windowLabel(scopeWindow)}</p>}
          </div>

          {radar.isPending ? (
            <Skeleton className="mx-auto aspect-square w-full max-w-[22rem] rounded-full sm:max-w-[30rem]" />
          ) : radar.isError && (!radar.data || (all.length === 0 && kept === 'failed')) ? (
            <ErrorState error={radar.error} onRetry={() => void radar.refetch()} />
          ) : all.length === 0 && kept === 'asking' ? (
            <EmptyState icon="radar" title={t.keptTitle} body={fmt(t.keptBody, { ago: keptFrom })} />
          ) : all.length === 0 && justSetUp(setUpAt) ? (
            <EmptyState icon="radar" title={t.firstTitle} body={t.firstBody} />
          ) : wentThrough ? (
            <EmptyState
              icon="radar"
              title={t.doneTitle}
              body={
                hiddenJobs > 0
                  ? fmt(hiddenJobs === 1 ? t.doneHiddenOne : t.doneHidden, { n: hiddenJobs })
                  : t.doneHandled
              }
              action={
                <div className="flex flex-wrap gap-2">
                  {hiddenJobs > 0 && (
                    <ButtonLink to="/matches?band=HIDDEN" size="sm" variant="primary">
                      {t.seeHidden}
                    </ButtonLink>
                  )}
                  <ButtonLink to="/settings#preferences" size="sm">
                    {t.emptyAction}
                  </ButtonLink>
                </div>
              }
            />
          ) : all.length === 0 ? (
            <EmptyState
              icon="radar"
              title={t.emptyTitle}
              body={t.emptyBody}
              action={
                <ButtonLink to="/settings#preferences" size="sm">
                  {t.emptyAction}
                </ButtonLink>
              }
            />
          ) : (
            <>
              {levelOptions.length > 2 && (
                <div>
                  <GlidePills
                    label={t.filterLabel}
                    value={level}
                    options={levelOptions}
                    onChange={(id) => {
                      setLevel(id);
                      setPicked(null);
                    }}
                  />
                </div>
              )}
              <Radar
                className="mx-auto w-full max-w-[22rem] sm:max-w-[30rem]"
                matches={onScope}
                windowMinutes={scopeWindow}
                selectedId={selected?.postingId ?? null}
                onSelect={setPicked}
                onOpen={(id) => void navigate(`/postings/${id}`)}
              />
              <Legend />
              <p className="-mt-2 text-center text-xs text-ink-3">{t.howToRead}</p>
              {offScope > 0 && (
                <Link
                  to="/matches?band=ALL"
                  className="self-center text-sm font-medium text-accent-strong hover:underline"
                >
                  {fmt(t.moreOffScope, { n: offScope })}
                </Link>
              )}
              {selected && (
                <Cards
                  items={ranked}
                  selected={selected}
                  position={fmt(t.position, { i: pickedIndex + 1, n: ranked.length })}
                  onPick={setPicked}
                  onPrev={() => step(-1)}
                  onNext={() => step(1)}
                  onSave={(m) => actions.toggleSave(m)}
                  onOpen={(m) => void navigate(`/postings/${m.postingId}`)}
                />
              )}
            </>
          )}
          {sweep && (
            <p className="figure border-t border-line pt-3 text-center text-xs text-ink-3">
              {fmt(sweep.answering === 1 ? t.sweepOne : t.sweep, {
                ago: formatAgeSince(sweep.at),
                n: sweep.answering,
              })}
            </p>
          )}
        </Panel>

        {/* Top picks: a row of cards to swipe on phones, a full-width row under both columns on desktop. */}
        {feed.picks.length > 0 && (
          <section
            className="order-2 flex min-w-0 flex-col gap-3 lg:order-3 lg:col-span-2"
            aria-labelledby="picks-title"
          >
            <SectionHead id="picks-title" title={t.picksTitle} hint={t.picksHint} more="/matches?band=TOP" />
            <ul className="-mx-4 flex snap-x snap-mandatory scroll-px-4 gap-3 overflow-x-auto px-4 pb-1 scrollbar-none md:mx-0 md:px-0">
              {feed.picks.map((m) => (
                <li key={m.postingId} className="w-[16.5rem] shrink-0 snap-start">
                  <PickCard match={m} onSave={() => actions.toggleSave(m)} />
                </li>
              ))}
            </ul>
          </section>
        )}

        <div className="order-3 flex min-w-0 flex-col gap-6 lg:order-2">
          {radar.isPending ? (
            <Panel className="flex flex-col gap-3 p-5">
              <Skeleton className="h-6 w-1/2" />
              <Skeleton className="h-16" />
              <Skeleton className="h-16" />
            </Panel>
          ) : (
            <>
              <ListSection
                id="fresh-title"
                title={t.freshTitle}
                hint={t.freshHint}
                more="/matches?band=ALL&days=1"
                items={feed.fresh}
                date="age"
                actions={actions}
              />
              <ListSection
                id="closing-title"
                title={t.closingTitle}
                hint={t.closingHint}
                more="/matches?band=DEADLINE"
                items={feed.closing}
                date="deadline"
                actions={actions}
              />
            </>
          )}
        </div>
      </div>
    </Page>
  );
}

/** One number you can tap: what it counts and where its full list is. */
function Stat({ to, value, label, dot }: { to: string; value: ReactNode; label: string; dot: string }) {
  return (
    <li>
      <Link
        to={to}
        className="flex h-full flex-col justify-between gap-2 rounded-lg border border-line bg-surface p-3 shadow-[var(--edge)] transition-colors hover:border-line-strong active:bg-raised max-sm:px-2.5"
      >
        <span className="figure text-2xl leading-none font-semibold text-ink">
          {value === null ? <Skeleton className="h-6 w-8" /> : value}
        </span>
        <span className="flex items-center gap-1.5 text-xs leading-tight whitespace-nowrap text-ink-2">
          <span aria-hidden className="size-2 shrink-0 rounded-full" style={{ background: dot }} />
          {label}
        </span>
      </Link>
    </li>
  );
}

/** The fit colours, so the points read without a key elsewhere. */
function Legend() {
  return (
    <ul aria-label={t.legendLabel} className="flex justify-center gap-4 text-xs text-ink-2">
      {FIT_LEVELS.map((l) => (
        <li key={l} className="flex items-center gap-1.5">
          <span
            aria-hidden
            className="size-2 rounded-full"
            style={{ background: fitColor[l], boxShadow: `0 0 6px ${fitColor[l]}` }}
          />
          {en.fitLevels[l]}
        </li>
      ))}
    </ul>
  );
}

/**
 * The jobs on the scope as a row of cards, best fit first. Swiping to a card picks its point on
 * the scope, and tapping a point brings its card into view. The arrows do the same for keyboards.
 */
function Cards({
  items,
  selected,
  position,
  onPick,
  onPrev,
  onNext,
  onSave,
  onOpen,
}: {
  items: MatchSummary[];
  selected: MatchSummary;
  position: string;
  onPick: (id: string) => void;
  onPrev: () => void;
  onNext: () => void;
  onSave: (m: MatchSummary) => void;
  onOpen: (m: MatchSummary) => void;
}) {
  const motion = !usePrefersReducedMotion();
  const selectedId = selected.postingId;
  const rowRef = useRef<HTMLUListElement>(null);
  // While the row scrolls because a point was tapped, its scroll events must not pick again.
  const steering = useRef(false);
  const settle = useRef<number | undefined>(undefined);

  useEffect(() => {
    const row = rowRef.current;
    const card = row?.querySelector<HTMLElement>(`[data-card="${CSS.escape(selectedId)}"]`);
    if (!row || !card) return;
    const rowBox = row.getBoundingClientRect();
    const cardBox = card.getBoundingClientRect();
    const left = row.scrollLeft + (cardBox.left - rowBox.left) - (row.clientWidth - cardBox.width) / 2;
    if (Math.abs(row.scrollLeft - left) < 2) return;
    steering.current = true;
    if (typeof row.scrollTo === 'function') row.scrollTo({ left, behavior: motion ? 'smooth' : 'auto' });
    window.clearTimeout(settle.current);
    settle.current = window.setTimeout(() => {
      steering.current = false;
    }, 450);
  }, [selectedId, motion]);

  useEffect(() => () => window.clearTimeout(settle.current), []);

  const onScroll = () => {
    const row = rowRef.current;
    if (!row) return;
    window.clearTimeout(settle.current);
    settle.current = window.setTimeout(() => {
      if (steering.current) {
        steering.current = false;
        return;
      }
      // The card nearest the middle of the row once it stops is the picked one.
      const rowBox = row.getBoundingClientRect();
      const middle = rowBox.left + rowBox.width / 2;
      let best: { id: string; d: number } | null = null;
      for (const el of row.querySelectorAll<HTMLElement>('[data-card]')) {
        const box = el.getBoundingClientRect();
        const d = Math.abs(box.left + box.width / 2 - middle);
        if (!best || d < best.d) best = { id: el.dataset.card ?? '', d };
      }
      if (best?.id && best.id !== selectedId) onPick(best.id);
    }, 120);
  };

  return (
    <section aria-label={t.cardsLabel} className="flex min-w-0 flex-col gap-3">
      <div className="flex items-center justify-between gap-2">
        <FitMark level={levelOf(selected)} />
        <div className="flex items-center gap-1">
          <span className="figure mr-1 text-xs text-ink-3" aria-live="polite">
            {position}
          </span>
          {items.length > 1 && (
            <>
              <IconButton icon="chevronLeft" label={t.prev} size="sm" onClick={onPrev} />
              <IconButton icon="chevronRight" label={t.next} size="sm" onClick={onNext} />
            </>
          )}
        </div>
      </div>
      <ul
        ref={rowRef}
        onScroll={onScroll}
        className="-mx-4 flex snap-x snap-mandatory items-stretch gap-3 overflow-x-auto px-4 pb-1 scrollbar-none sm:-mx-5 sm:px-5"
      >
        {items.map((m) => (
          <li
            key={m.postingId}
            data-card={m.postingId}
            className={cn(
              'flex shrink-0 snap-center',
              items.length === 1 ? 'w-full' : 'w-[86%] sm:w-[22rem]',
            )}
          >
            <PickedCard
              match={m}
              selected={m.postingId === selectedId}
              onSave={() => onSave(m)}
              onOpen={() => onOpen(m)}
              onFocus={() => onPick(m.postingId)}
            />
          </li>
        ))}
      </ul>
      {items.length > 1 && (
        <div aria-hidden className="flex justify-center gap-1.5">
          {items.map((m) => (
            <span
              key={m.postingId}
              className={cn(
                'h-1.5 rounded-full transition-all duration-200',
                m.postingId === selectedId ? 'w-4 bg-accent' : 'w-1.5 bg-line-strong',
              )}
            />
          ))}
        </div>
      )}
    </section>
  );
}

/** One job on the scope: enough to decide, with the two things you do next. */
function PickedCard({
  match,
  selected,
  onSave,
  onOpen,
  onFocus,
}: {
  match: MatchSummary;
  selected: boolean;
  onSave: () => void;
  onOpen: () => void;
  onFocus: () => void;
}) {
  const saved = match.feedback === 'SAVED';
  const remote = match.remotePolicy === 'UNKNOWN' ? null : labelOf(en.remote, match.remotePolicy);
  const where = [match.companyName, match.location, remote];
  return (
    <article
      aria-label={selected ? t.pickedLabel : undefined}
      aria-current={selected || undefined}
      onFocusCapture={onFocus}
      className={cn(
        'flex w-full flex-col rounded-md border bg-raised/50 p-4 transition-colors duration-200',
        selected ? 'border-accent/70' : 'border-line',
      )}
    >
      <h3 className="line-clamp-2 text-lg leading-snug font-semibold text-ink">{match.title}</h3>
      {where.some(Boolean) && (
        <p className="mt-0.5 truncate text-sm text-ink-2">
          <Joined parts={where} />
        </p>
      )}
      <p className="figure mt-1 text-xs text-ink-3">
        {match.fitScore !== null && match.fitScore !== undefined && `${Math.round(match.fitScore)}% · `}
        {formatAge(match.ageMinutes)}
        {match.deadline && ` · ${fmt(t.closes, { date: formatDate(match.deadline) })}`}
      </p>
      {match.reason && <p className="mt-2 line-clamp-2 text-sm text-ink-2">{match.reason}</p>}
      <div className="mt-auto flex gap-2 pt-4">
        <Button variant="primary" size="sm" className="flex-1" onClick={onOpen}>
          {t.openJob}
        </Button>
        <Button variant="secondary" size="sm" aria-pressed={saved} onClick={onSave}>
          <Icon name="bookmark" size={16} className={cn(saved && 'text-accent')} />
          {saved ? en.matches.saved : t.save}
        </Button>
      </div>
    </article>
  );
}

/** A card in the top picks row: enough to decide whether to open it. */
function PickCard({ match, onSave }: { match: MatchSummary; onSave: () => void }) {
  const saved = match.feedback === 'SAVED';
  return (
    <article className="relative flex h-full flex-col gap-2 rounded-lg border border-line bg-surface p-4 shadow-[var(--edge)] transition-colors hover:border-line-strong">
      <div className="flex items-center justify-between gap-2">
        <FitMark level={levelOf(match)} />
        <IconButton
          icon="bookmark"
          label={saved ? t.unsave : t.save}
          size="sm"
          aria-pressed={saved}
          onClick={onSave}
          className={cn('relative z-10 -my-1 -mr-2', saved && 'text-accent')}
        />
      </div>
      <h3 className="line-clamp-2 leading-snug font-semibold text-ink">
        <Link to={`/postings/${match.postingId}`} className="after:absolute after:inset-0 after:rounded-lg">
          {match.title}
        </Link>
      </h3>
      <p className="truncate text-sm text-ink-2">{match.companyName}</p>
      <p className="figure mt-auto text-xs text-ink-3">
        <Joined parts={[match.location, formatAge(match.ageMinutes)]} />
      </p>
    </article>
  );
}

function SectionHead({ id, title, hint, more }: { id: string; title: string; hint: string; more?: string }) {
  return (
    <div className="flex items-baseline justify-between gap-3">
      <div className="min-w-0">
        <h2 id={id} className="text-lg font-semibold">
          {title}
        </h2>
        <p className="text-sm text-ink-3">{hint}</p>
      </div>
      {more && (
        <Link to={more} className="shrink-0 text-sm font-medium text-accent-strong hover:underline">
          {t.seeAll}
        </Link>
      )}
    </div>
  );
}

function ListSection({
  id,
  title,
  hint,
  more,
  items,
  date,
  actions,
}: {
  id: string;
  title: string;
  hint: string;
  more: string;
  items: MatchSummary[];
  /** The date this list is about. */
  date: 'age' | 'deadline';
  actions: ReturnType<typeof useMatchActions>;
}) {
  if (items.length === 0) return null;
  return (
    <section className="flex flex-col gap-3" aria-labelledby={id}>
      <SectionHead id={id} title={title} hint={hint} />
      {/* A few short cards only: the Radar is a glance, the full list lives in Matches. */}
      <ul className="overflow-hidden rounded-lg border border-line bg-surface shadow-[var(--edge)]">
        {items.map((m) => (
          <li key={m.postingId} className="border-b border-line last:border-b-0">
            <MatchRow match={m} onSave={actions.toggleSave} onHide={actions.hide} compact={date} />
          </li>
        ))}
      </ul>
      <ButtonLink to={more} variant="secondary" className="self-start">
        {t.seeMore}
      </ButtonLink>
    </section>
  );
}
