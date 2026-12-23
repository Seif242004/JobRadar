import { isShownBand, type FitLevel } from '@/api/common';
import { levelOf, type MatchSummary } from '@/api/matching';

/**
 * Pure geometry for the radar, shared by the SVG scope and the layer of buttons on top of it so
 * both agree on where a job is.
 *
 * Coordinates are unit-disc: (0,0) is the centre, radius 1 is the rim, +y is north. Angles are
 * measured clockwise from north.
 *
 * The disc is split into plain-word zones (Today, This week, Earlier) of equal width, and a job
 * sits inside its zone by age. Each zone gets the same room however many jobs it holds, so a busy
 * morning no longer squeezes into a sliver near the centre the way a log scale did.
 */

const MINUTE_DAY = 24 * 60;
const MINUTE_WEEK = 7 * MINUTE_DAY;

/** Jobs start outside the count in the middle and stop just inside the rim. */
export const INNER_RADIUS = 0.24;
export const OUTER_RADIUS = 0.95;

export const DEFAULT_MAX_AGE_MINUTES = 21 * MINUTE_DAY;

const clamp01 = (v: number) => Math.min(1, Math.max(0, v));

export type ZoneKey = 'today' | 'week' | 'earlier';

export interface Zone {
  key: ZoneKey;
  /** Ages this zone covers, in minutes: from inclusive, to exclusive. */
  fromMinutes: number;
  toMinutes: number;
  /** Where it sits on the disc. */
  inner: number;
  outer: number;
}

const ZONE_BOUNDS: [ZoneKey, number, number][] = [
  ['today', 0, MINUTE_DAY],
  ['week', MINUTE_DAY, MINUTE_WEEK],
  ['earlier', MINUTE_WEEK, Number.POSITIVE_INFINITY],
];

/**
 * The zones a scope reaching back `windowMinutes` shows, the last one ending at the window.
 * With `ages`, a busier zone gets more room (by the square root of its count, so one busy zone
 * never squeezes the others to nothing); without, the zones share the disc equally.
 */
export function zonesFor(windowMinutes: number = DEFAULT_MAX_AGE_MINUTES, ages?: number[]): Zone[] {
  const window = Math.max(60, windowMinutes);
  const shown = ZONE_BOUNDS.filter(([, from]) => from < window);
  const weights = shown.map(([, from, to]) =>
    ages ? 1 + Math.sqrt(ages.filter((a) => a >= from && a < Math.min(to, window + 1)).length) : 1,
  );
  const total = weights.reduce((a, b) => a + b, 0);
  let inner = INNER_RADIUS;
  return shown.map(([key, from, to], i) => {
    const width = ((weights[i] ?? 1) / total) * (OUTER_RADIUS - INNER_RADIUS);
    const zone = { key, fromMinutes: from, toMinutes: Math.min(to, window), inner, outer: inner + width };
    inner += width;
    return zone;
  });
}

/** Posting age → distance from the centre: newer is closer, placed within its zone by age. */
export function ageToRadius(ageMinutes: number, zones: Zone[]): number {
  const age = Math.max(0, ageMinutes);
  const zone = zones.find((z) => age < z.toMinutes) ?? zones[zones.length - 1];
  if (!zone) return OUTER_RADIUS;
  const t = clamp01((age - zone.fromMinutes) / Math.max(1, zone.toMinutes - zone.fromMinutes));
  // Most of a day's jobs are only hours old; a square root gives those first hours more room.
  const eased = zone.key === 'today' ? Math.sqrt(t) : t;
  return zone.inner + eased * (zone.outer - zone.inner);
}

/**
 * The shortest window the scope zooms to: a week, so Today and This week always show as two rings
 * and a quiet day doesn't turn the whole disc into one zone.
 */
const MIN_WINDOW_MINUTES = MINUTE_WEEK;

/**
 * How far back the scope reaches: just past the oldest job it shows, never beyond the user's own
 * limit and never under a week. With a fixed three-week window a handful of recent jobs all sat in
 * the middle and the disc looked empty; zooming to the data spreads them out.
 */
export function fitWindow(matches: Pick<MatchSummary, 'ageMinutes'>[], maxAgeMinutes: number): number {
  const ages = matches.map((m) => m.ageMinutes).filter((a) => a <= maxAgeMinutes);
  if (ages.length === 0) return maxAgeMinutes;
  const oldest = Math.max(...ages);
  return Math.min(maxAgeMinutes, Math.max(MIN_WINDOW_MINUTES, Math.ceil(oldest * 1.1)));
}

/** Fit → dot diameter in CSS pixels. Strong fits are big enough to carry a company initial. */
export function fitToSize(fit: number | null | undefined): number {
  const t = fit === null || fit === undefined || Number.isNaN(fit) ? 0 : clamp01(fit / 100);
  return 9 + 13 * Math.pow(t, 1.4);
}

/** Dots this size and up show the company's initial. */
export const INITIAL_MIN_SIZE = 17;

/** FNV-1a: a stable hash so a posting keeps its bearing across reloads. */
export function hashUnit(id: string): number {
  let h = 0x811c9dc5;
  for (let i = 0; i < id.length; i++) {
    h ^= id.charCodeAt(i);
    h = Math.imul(h, 0x01000193);
  }
  // Final mix (from MurmurHash3) so ids that differ in one character still land far apart.
  h ^= h >>> 16;
  h = Math.imul(h, 0x85ebca6b);
  h ^= h >>> 13;
  h = Math.imul(h, 0xc2b2ae35);
  h ^= h >>> 16;
  return (h >>> 0) / 0x100000000;
}

/**
 * A narrow lane at north is kept clear so the zone names printed there never sit under a job.
 * Half-width in radians (about 17 degrees).
 */
export const LABEL_LANE = 0.3;

/**
 * Bearing of a job. With tracks, each track owns a sector of the disc so filtering by track reads
 * as "looking in one direction". Bearings never fall in the label lane at north.
 */
export function bearingFor(postingId: string, sector?: { index: number; count: number }): number {
  const h = hashUnit(postingId);
  const usable = Math.PI * 2 - 2 * LABEL_LANE;
  if (!sector || sector.count <= 1) return LABEL_LANE + h * usable;
  const width = usable / sector.count;
  return LABEL_LANE + (sector.index + 0.06 + 0.88 * h) * width;
}

export function polarToXY(radius: number, bearing: number): { x: number; y: number } {
  return { x: Math.sin(bearing) * radius, y: Math.cos(bearing) * radius };
}

/** Unit-disc point → percentage offsets for absolutely positioned DOM elements. */
export function toPercent(x: number, y: number): { left: number; top: number } {
  return { left: (x + 1) * 50, top: (1 - y) * 50 };
}

/** The company's first letter or digit, for the strong fits' dots. */
export function initialOf(company: string | null | undefined): string {
  const ch = /[\p{L}\p{N}]/u.exec(company ?? '')?.[0];
  return ch ? ch.toLocaleUpperCase() : '';
}

export interface Blip {
  id: string;
  x: number;
  y: number;
  radius: number;
  bearing: number;
  /** Diameter in CSS pixels. */
  size: number;
  /** Top, good or possible: the dot's colour. */
  level: FitLevel;
  /** Posted in the last day: the dot pulses. */
  fresh: boolean;
  /** The company initial, on dots big enough to hold it. */
  initial: string;
  match: MatchSummary;
}

export interface BlipOptions {
  windowMinutes?: number;
  /** Track ids in display order; postings are placed in their track's sector. */
  trackIds?: string[];
}

/** Distance (unit disc) two dot centres keep apart when there is room. */
const MIN_GAP = 0.085;
const SPREAD_ROUNDS = 40;

function clampToUsable(bearing: number): number {
  const turn = Math.PI * 2;
  const b = ((bearing % turn) + turn) % turn;
  return Math.min(turn - LABEL_LANE, Math.max(LABEL_LANE, b));
}

/**
 * Nudges bearings so dots of a similar age don't cover each other. Radius (age) never changes and
 * the label lane stays clear. Deterministic: the same jobs always give the same picture.
 */
export function spread(points: { radius: number; bearing: number }[]): void {
  const turn = Math.PI * 2;
  for (let round = 0; round < SPREAD_ROUNDS; round++) {
    let moved = false;
    for (let i = 0; i < points.length; i++) {
      for (let j = i + 1; j < points.length; j++) {
        const a = points[i];
        const b = points[j];
        if (!a || !b) continue;
        const pa = polarToXY(a.radius, a.bearing);
        const pb = polarToXY(b.radius, b.bearing);
        const d = Math.hypot(pa.x - pb.x, pa.y - pb.y);
        if (d >= MIN_GAP) continue;
        // Push apart along the ring by the missing gap, shared by both, as an angle at their radius.
        const r = Math.max(0.1, (a.radius + b.radius) / 2);
        let diff = (b.bearing - a.bearing) % turn;
        if (diff > Math.PI) diff -= turn;
        if (diff < -Math.PI) diff += turn;
        const dir = diff >= 0 ? 1 : -1;
        const push = ((MIN_GAP - d) / r / 2) * 0.6;
        a.bearing -= dir * push;
        b.bearing += dir * push;
        moved = true;
      }
    }
    for (const p of points) p.bearing = clampToUsable(p.bearing);
    if (!moved) break;
  }
}

/**
 * Spreads the jobs in each zone over the zone's whole width, newest innermost, keeping their order
 * by age. Placing them by exact age piled a morning's jobs (all a few hours old) in a tight ring
 * around the count and left the rest of the zone empty.
 */
export function rankWithinZones(
  points: { m: { ageMinutes: number }; radius: number }[],
  zones: Zone[],
): void {
  for (const zone of zones) {
    const inZone = points
      .filter((p) => p.radius >= zone.inner - 1e-9 && p.radius <= zone.outer + 1e-9)
      .sort((a, b) => a.m.ageMinutes - b.m.ageMinutes);
    const n = inZone.length;
    if (n === 0) continue;
    const pad = Math.min(0.06, (zone.outer - zone.inner) * 0.15);
    const from = zone.inner + pad;
    const width = zone.outer - zone.inner - 2 * pad;
    inZone.forEach((p, i) => {
      p.radius = n === 1 ? from + width / 2 : from + (i / (n - 1)) * width;
    });
  }
}

/**
 * Spreads the jobs that share a sector evenly around it, in the order their own hash gives, with a
 * small wobble so the picture doesn't look like a clock face. Random bearings alone often left a
 * handful of jobs bunched in one half of the disc and the other half empty.
 */
export function evenOut(
  points: { m: { postingId: string; trackId?: string | null }; bearing: number }[],
): void {
  const groups = new Map<string, typeof points>();
  for (const p of points) {
    const key = p.m.trackId ?? '';
    groups.set(key, [...(groups.get(key) ?? []), p]);
  }
  for (const group of groups.values()) {
    if (group.length < 2) continue;
    const bearings = group.map((p) => p.bearing);
    const from = Math.min(...bearings);
    const to = Math.max(...bearings);
    // A whole-disc group spreads over the usable circle; a sector keeps to its own arc.
    const sector = groups.size > 1 && to - from < Math.PI * 1.5;
    const start = sector ? from : LABEL_LANE;
    const width = sector ? to - from : Math.PI * 2 - 2 * LABEL_LANE;
    const order = [...group].sort((a, b) => hashUnit(a.m.postingId) - hashUnit(b.m.postingId));
    const slot = width / (sector ? Math.max(1, order.length - 1) : order.length);
    order.forEach((p, i) => {
      const wobble = (hashUnit(`${p.m.postingId}:w`) - 0.5) * 0.4 * slot;
      p.bearing = sector
        ? start + i * slot + (i > 0 && i < order.length - 1 ? wobble : 0)
        : start + (i + 0.5) * slot + wobble;
    });
  }
}

/** How many dots the radar draws at most; past this it stops being readable on a phone. */
export const MAX_DOTS = 8;

/**
 * The few matches worth a dot: fit times freshness, where freshness halves every day, so a strong
 * new job beats a slightly stronger old one. Unscored jobs count as a fit of 0 and go last.
 */
export function topForScope<T extends Pick<MatchSummary, 'fitScore' | 'ageMinutes'>>(
  matches: T[],
  limit: number = MAX_DOTS,
): T[] {
  const score = (m: T) => (m.fitScore ?? 0) * 0.5 ** (m.ageMinutes / MINUTE_DAY);
  return [...matches].sort((a, b) => score(b) - score(a) || a.ageMinutes - b.ageMinutes).slice(0, limit);
}

/** The matches a scope reaching back `windowMinutes` draws. */
function onScope(matches: MatchSummary[], windowMinutes: number): MatchSummary[] {
  return matches.filter((m) => isShownBand(m.band) && m.ageMinutes <= windowMinutes);
}

/** The zones for these matches, sized by how many fall in each; the rings and the dots share it. */
export function zonesForMatches(matches: MatchSummary[], windowMinutes: number): Zone[] {
  return zonesFor(
    windowMinutes,
    onScope(matches, windowMinutes).map((m) => m.ageMinutes),
  );
}

const LEVEL_ORDER: Record<FitLevel, number> = { POSSIBLE: 0, GOOD: 1, TOP: 2 };

export function toBlips(matches: MatchSummary[], options: BlipOptions = {}): Blip[] {
  const window = options.windowMinutes ?? DEFAULT_MAX_AGE_MINUTES;
  const inWindow = onScope(matches, window);
  const zones = zonesForMatches(matches, window);
  const tracks = options.trackIds ?? [];
  // INELIGIBLE matches failed a hard filter; they have no place on the scope.
  const points = inWindow.map((m) => {
    const index = m.trackId ? tracks.indexOf(m.trackId) : -1;
    return {
      m,
      radius: ageToRadius(m.ageMinutes, zones),
      bearing: bearingFor(m.postingId, index >= 0 ? { index, count: tracks.length } : undefined),
    };
  });
  rankWithinZones(points, zones);
  evenOut(points);
  spread(points);
  return (
    points
      .map(({ m, radius, bearing }) => {
        const { x, y } = polarToXY(radius, bearing);
        const size = fitToSize(m.fitScore);
        return {
          id: m.postingId,
          x,
          y,
          radius,
          bearing,
          size,
          level: levelOf(m),
          fresh: m.ageMinutes < MINUTE_DAY,
          initial: size >= INITIAL_MIN_SIZE ? initialOf(m.companyName) : '',
          match: m,
        };
      })
      // Weak first, strong last: drawn in this order so the best fits sit on top.
      .sort((a, b) => LEVEL_ORDER[a.level] - LEVEL_ORDER[b.level] || a.size - b.size)
  );
}

/**
 * The landing page's hero scope stays a dark instrument face in both themes; these colours are
 * for it. The radar page itself takes its colours from the theme.
 */
export const SCOPE_COLORS = {
  background: hex('#0a0a0c'),
  ring: hex('#26262c'),
  sweep: hex('#ff4757'),
};

export function hex(value: string): [number, number, number] {
  const v = value.replace('#', '');
  const n = parseInt(v.length === 3 ? v.replace(/./g, (c) => c + c) : v, 16);
  return [((n >> 16) & 255) / 255, ((n >> 8) & 255) / 255, (n & 255) / 255];
}

export const rgbCss = ([r, g, b]: [number, number, number], alpha = 1) =>
  `rgb(${Math.round(r * 255)} ${Math.round(g * 255)} ${Math.round(b * 255)} / ${alpha})`;

/** One full sweep every 6 seconds. */
export const SWEEP_PERIOD_MS = 6000;
