import { isShownBand, type Band } from '@/api/common';
import type { MatchSummary } from '@/api/matching';

/**
 * Pure geometry for the radar, shared by the WebGL renderer, the SVG fallback and the DOM
 * interaction layer so all three agree on where a blip is.
 *
 * Coordinates are unit-disc: (0,0) is the centre, radius 1 is the rim, +y is north.
 * Angles are measured clockwise from north, like a real radar display.
 */

/** Freshness scale (minutes). Log-shaped so the first hours get most of the disc. */
const AGE_TAU_MINUTES = 90;
/** Blips start just outside the centre mark and stop just inside the rim. */
export const INNER_RADIUS = 0.07;
export const OUTER_RADIUS = 0.95;

export const DEFAULT_MAX_AGE_MINUTES = 21 * 24 * 60;

const clamp01 = (v: number) => Math.min(1, Math.max(0, v));

/** Posting age → distance from the centre. Fresh is close: 0 min sits at INNER_RADIUS. */
export function ageToRadius(ageMinutes: number, maxAgeMinutes: number = DEFAULT_MAX_AGE_MINUTES): number {
  const age = Math.max(0, ageMinutes);
  const max = Math.max(1, maxAgeMinutes);
  const t = clamp01(Math.log1p(age / AGE_TAU_MINUTES) / Math.log1p(max / AGE_TAU_MINUTES));
  return INNER_RADIUS + t * (OUTER_RADIUS - INNER_RADIUS);
}

/** Inverse of ageToRadius, for labelling rings. */
export function radiusToAge(radius: number, maxAgeMinutes: number = DEFAULT_MAX_AGE_MINUTES): number {
  const t = clamp01((radius - INNER_RADIUS) / (OUTER_RADIUS - INNER_RADIUS));
  return AGE_TAU_MINUTES * Math.expm1(t * Math.log1p(Math.max(1, maxAgeMinutes) / AGE_TAU_MINUTES));
}

/**
 * Fit (0-100) → brightness in [0.22, 1]. A power curve so that a 90 stands out clearly from a
 * 70, while weak fits stay visible but dim. Unscored postings get the floor.
 */
export function fitToIntensity(fit: number | null | undefined): number {
  if (fit === null || fit === undefined || Number.isNaN(fit)) return 0.22;
  const t = clamp01(fit / 100);
  return 0.22 + 0.78 * Math.pow(t, 1.6);
}

/** Fit → blip diameter in CSS pixels. */
export function fitToSize(fit: number | null | undefined): number {
  const t = fit === null || fit === undefined ? 0 : clamp01(fit / 100);
  return 5 + 9 * Math.pow(t, 1.3);
}

/** FNV-1a: a stable hash so a posting keeps its bearing across reloads. */
export function hashUnit(id: string): number {
  let h = 0x811c9dc5;
  for (let i = 0; i < id.length; i++) {
    h ^= id.charCodeAt(i);
    h = Math.imul(h, 0x01000193);
  }
  return (h >>> 0) / 0x100000000;
}

/**
 * Bearing of a blip. With tracks, each track owns a sector of the disc (with a small gap at the
 * borders) so filtering by track reads as "looking in one direction".
 */
export function bearingFor(postingId: string, sector?: { index: number; count: number }): number {
  const h = hashUnit(postingId);
  if (!sector || sector.count <= 1) return h * Math.PI * 2;
  const within = 0.08 + 0.84 * h;
  return ((sector.index + within) / sector.count) * Math.PI * 2;
}

export function polarToXY(radius: number, bearing: number): { x: number; y: number } {
  return { x: Math.sin(bearing) * radius, y: Math.cos(bearing) * radius };
}

/** Unit-disc point → percentage offsets for absolutely positioned DOM elements. */
export function toPercent(x: number, y: number): { left: number; top: number } {
  return { left: (x + 1) * 50, top: (1 - y) * 50 };
}

/** How far (0..1 of a turn) the sweep has travelled past a bearing. 0 = just lit. */
export function sweepLag(bearing: number, sweep: number): number {
  const turn = Math.PI * 2;
  return ((((sweep - bearing) % turn) + turn) % turn) / turn;
}

export interface Blip {
  id: string;
  x: number;
  y: number;
  radius: number;
  bearing: number;
  intensity: number;
  size: number;
  band: Band;
  match: MatchSummary;
}

export interface BlipOptions {
  maxAgeMinutes?: number;
  /** Track ids in display order; postings are placed in their track's sector. */
  trackIds?: string[];
}

export function toBlips(matches: MatchSummary[], options: BlipOptions = {}): Blip[] {
  const maxAge = options.maxAgeMinutes ?? DEFAULT_MAX_AGE_MINUTES;
  const tracks = options.trackIds ?? [];
  return (
    matches
      // INELIGIBLE matches failed a hard filter; they have no place on the scope.
      .flatMap((m) => (isShownBand(m.band) && m.ageMinutes <= maxAge ? [{ m, band: m.band }] : []))
      .map(({ m, band }) => {
        const index = m.trackId ? tracks.indexOf(m.trackId) : -1;
        const bearing = bearingFor(m.postingId, index >= 0 ? { index, count: tracks.length } : undefined);
        const radius = ageToRadius(m.ageMinutes, maxAge);
        const { x, y } = polarToXY(radius, bearing);
        return {
          id: m.postingId,
          x,
          y,
          radius,
          bearing,
          intensity: fitToIntensity(m.fitScore),
          size: fitToSize(m.fitScore),
          band,
          match: m,
        };
      })
      // Dim first, bright last: the renderers draw in this order so strong fits sit on top.
      .sort((a, b) => a.intensity - b.intensity)
  );
}

/** Rings at meaningful ages: 1 hour, 6 hours, 1 day, 1 week, 3 weeks. */
export const RING_AGES_MINUTES = [60, 360, 1440, 10080, 30240] as const;

export function rings(
  maxAgeMinutes: number = DEFAULT_MAX_AGE_MINUTES,
): { ageMinutes: number; radius: number; label: string }[] {
  return RING_AGES_MINUTES.filter((a) => a <= maxAgeMinutes).map((ageMinutes) => ({
    ageMinutes,
    radius: ageToRadius(ageMinutes, maxAgeMinutes),
    label: ringLabel(ageMinutes),
  }));
}

export function ringLabel(ageMinutes: number): string {
  if (ageMinutes < 1440) return `${Math.round(ageMinutes / 60)} h`;
  if (ageMinutes < 10080) return `${Math.round(ageMinutes / 1440)} d`;
  return `${Math.round(ageMinutes / 10080)} wk`;
}

/**
 * The scope is always a dark instrument panel (in both themes), so blips use one vivid palette
 * tuned for a dark background rather than the theme's text colours.
 */
export const RADAR_COLORS: Record<Band, [number, number, number]> = {
  HOT: hex('#f2555a'),
  WARM: hex('#e0a33e'),
  BACKLOG: hex('#8b93a7'),
  DEADLINE: hex('#9f8fe8'),
};
export const SCOPE_COLORS = {
  background: hex('#0b0d0e'),
  ring: hex('#2e3438'),
  sweep: hex('#3fb27f'),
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
export const sweepAngleAt = (timeMs: number) => ((timeMs % SWEEP_PERIOD_MS) / SWEEP_PERIOD_MS) * Math.PI * 2;
