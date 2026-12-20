import { useQuery } from '@tanstack/react-query';
import { useCallback, useMemo, useState, type ReactNode } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { FIT_LEVELS, type FitLevel, labelOf } from '@/api/common';
import { ingestionApi } from '@/api/ingestion';
import { levelOf, matchingApi, type MatchSummary } from '@/api/matching';
import { qk } from '@/api/queryKeys';
import { fitColor, isNewJob } from '@/components/domain/bands';
import { FitMark } from '@/components/domain/FitMark';
import { Button, ButtonLink, IconButton } from '@/components/ui/Button';
import { GlidePills } from '@/components/ui/Craft';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Icon } from '@/components/ui/Icon';
import { Joined } from '@/components/ui/Joined';
import { Page, Panel } from '@/components/ui/Page';
import { PullIndicator } from '@/components/ui/PullIndicator';
import { Skeleton } from '@/components/ui/Skeleton';
import { MatchRow } from '@/features/matches/MatchRow';
import { useMatchActions } from '@/features/matches/useMatchActions';
import { useProfile } from '@/features/matches/useProfile';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { useLastVisit } from '@/lib/motion';
import { useMediaQuery } from '@/lib/useMediaQuery';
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
  const maxAgeDays = Math.min(365, Math.max(1, profile.data?.preferences.maxPostingAgeDays ?? 21));
  const maxAge = maxAgeDays * DAY_MINUTES || DEFAULT_MAX_AGE_MINUTES;
  const actions = useMatchActions();

  // Ask only for jobs inside the user's age limit. The list is ranked by fit, so without this the
  // 100 best could all be older postings and the radar would show one or two dots.
  const radar = useQuery({
    queryKey: [...qk.matches.radar(trackId), maxAgeDays],
    queryFn: ({ signal }) =>
      matchingApi.list({ trackId, limit: 100, postedWithinDays: maxAgeDays }, null, signal),
    enabled: !profile.isLoading,
    refetchInterval: 60_000,
  });
  const stats = useQuery({
    queryKey: qk.matches.stats,
    queryFn: ({ signal }) => matchingApi.stats(signal),
    refetchInterval: 60_000,
  });
  const sources = useQuery({
    queryKey: qk.sources,
    queryFn: ({ signal }) => ingestionApi.sources(signal),
    staleTime: 5 * 60_000,
  });

  const { refetch: refetchRadar } = radar;
  const { refetch: refetchStats } = stats;
  const pull = usePullToRefresh(
    useCallback(() => Promise.all([refetchRadar(), refetchStats()]), [refetchRadar, refetchStats]),
    !useMediaQuery('(min-width: 48rem)'),
  );

  /** Every job the radar can show: not hidden, inside the user's own age limit. */
  const all = useMemo(
    () => (radar.data?.items ?? []).filter((m) => m.feedback !== 'HIDDEN' && m.ageMinutes <= maxAge),
    [radar.data, maxAge],
  );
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
    const picks = all
      .filter((m) => m.ageMinutes <= WEEK_MINUTES && levelOf(m) !== 'POSSIBLE')
      .sort(byFit)
      .slice(0, PICKS_SIZE);
    const shown = new Set(picks.map((m) => m.postingId));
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

  const today = useMemo(() => all.filter((m) => isNewJob(m.ageMinutes)).length, [all]);
  const best = useMemo(() => [...all].sort(byFit)[0] ?? null, [all]);

  // "3 new since you last looked", or the best fit right now when nothing is new.
  const lastVisit = useLastVisit('radar');
  const lede = useMemo(() => {
    if (!radar.data) return t.lede;
    if (all.length === 0) return t.quiet;
    if (lastVisit === null) return fmt(t.sinceFirst, { n: all.length });
    const now = Date.now();
    const fresh = all.filter((m) => now - m.ageMinutes * 60_000 > lastVisit).length;
    const ago = formatAgeSince(new Date(lastVisit).toISOString());
    if (fresh > 0) return fmt(fresh === 1 ? t.sinceLastOne : t.sinceLast, { n: fresh, ago });
    return best
      ? fmt(t.sinceLastBest, { title: best.title, company: best.companyName ?? '' })
      : t.sinceLastNone;
  }, [lastVisit, all, radar.data, best]);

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
      {tracks.length > 1 && (
        <GlidePills
          label={t.trackFilter}
          value={trackId ?? ''}
          options={[{ id: '', name: t.allTracks }, ...tracks.map((tr) => ({ id: tr.id, name: tr.name }))]}
          onChange={(id) => {
            const next = new URLSearchParams(params);
            if (id) next.set('track', id);
            else next.delete('track');
            setParams(next, { replace: true });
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

      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_26rem] lg:gap-8">
        {/* The radar and the job picked on it. */}
        <Panel className="order-1 flex flex-col gap-4 self-start p-4 sm:p-5">
          <div className="flex items-baseline justify-between gap-3">
            <h2 className="text-lg font-semibold">{t.scopeTitle}</h2>
            {all.length > 0 && <p className="figure text-xs text-ink-3">{windowLabel(scopeWindow)}</p>}
          </div>

          {radar.isPending ? (
            <Skeleton className="mx-auto aspect-square w-full max-w-[22rem] rounded-full sm:max-w-[30rem]" />
          ) : radar.isError ? (
            <ErrorState error={radar.error} onRetry={() => void radar.refetch()} />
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
              <p className="text-center text-xs text-ink-3">{t.howToRead}</p>
              {offScope > 0 && (
                <Link
                  to="/matches?band=ALL"
                  className="self-center text-sm font-medium text-accent-strong hover:underline"
                >
                  {fmt(t.moreOffScope, { n: offScope })}
                </Link>
              )}
              {selected && (
                <Picked
                  match={selected}
                  position={fmt(t.position, { i: pickedIndex + 1, n: ranked.length })}
                  onPrev={() => step(-1)}
                  onNext={() => step(1)}
                  onSave={() => actions.toggleSave(selected)}
                  onOpen={() => void navigate(`/postings/${selected.postingId}`)}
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
            <ul className="-mx-4 flex snap-x snap-mandatory gap-3 overflow-x-auto px-4 pb-1 scrollbar-none md:mx-0 md:px-0">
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
                actions={actions}
              />
              <ListSection
                id="closing-title"
                title={t.closingTitle}
                hint={t.closingHint}
                more="/matches?band=DEADLINE"
                items={feed.closing}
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
        className="flex h-full flex-col justify-between gap-2 rounded-lg border border-line bg-surface p-3 shadow-[var(--edge)] transition-colors hover:border-line-strong active:bg-raised"
      >
        <span className="figure text-2xl leading-none font-semibold text-ink">
          {value === null ? <Skeleton className="h-6 w-8" /> : value}
        </span>
        <span className="flex items-center gap-1.5 text-xs leading-tight text-ink-2">
          <span aria-hidden className="size-2 shrink-0 rounded-full" style={{ background: dot }} />
          {label}
        </span>
      </Link>
    </li>
  );
}

/** The job picked on the scope, with arrows to step through the rest by fit. */
function Picked({
  match,
  position,
  onPrev,
  onNext,
  onSave,
  onOpen,
}: {
  match: MatchSummary;
  position: string;
  onPrev: () => void;
  onNext: () => void;
  onSave: () => void;
  onOpen: () => void;
}) {
  const saved = match.feedback === 'SAVED';
  const remote = labelOf(en.remote, match.remotePolicy);
  const where = [match.companyName, match.location, remote];
  return (
    <article aria-label={t.pickedLabel} className="rounded-md border border-line bg-raised/50 p-4">
      <div className="flex items-center justify-between gap-2">
        <FitMark level={levelOf(match)} />
        <div className="flex items-center gap-1">
          <span className="figure mr-1 text-xs text-ink-3" aria-live="polite">
            {position}
          </span>
          <IconButton icon="chevronLeft" label={t.prev} size="sm" onClick={onPrev} />
          <IconButton icon="chevronRight" label={t.next} size="sm" onClick={onNext} />
        </div>
      </div>
      <div key={match.postingId} className="radar-pick">
        <h3 className="mt-2 line-clamp-2 text-lg leading-snug font-semibold text-ink">{match.title}</h3>
        {where.some(Boolean) && (
          <p className="mt-0.5 truncate text-sm text-ink-2">
            <Joined parts={where} />
          </p>
        )}
        <p className="figure mt-1 text-xs text-ink-3">
          {formatAge(match.ageMinutes)}
          {match.deadline && ` · ${fmt(t.closes, { date: formatDate(match.deadline) })}`}
        </p>
        {match.reason && <p className="mt-2 line-clamp-2 text-sm text-ink-2">{match.reason}</p>}
      </div>
      <div className="mt-4 flex gap-2">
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
  actions,
}: {
  id: string;
  title: string;
  hint: string;
  more: string;
  items: MatchSummary[];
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
            <MatchRow match={m} onSave={actions.toggleSave} onHide={actions.hide} compact />
          </li>
        ))}
      </ul>
      <ButtonLink to={more} variant="secondary" className="self-start">
        {t.seeMore}
      </ButtonLink>
    </section>
  );
}
