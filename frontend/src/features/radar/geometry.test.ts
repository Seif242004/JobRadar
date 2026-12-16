import { describe, expect, it } from 'vitest';
import type { MatchSummary } from '@/api/matching';
import {
  DEFAULT_MAX_AGE_MINUTES,
  INNER_RADIUS,
  OUTER_RADIUS,
  ageToRadius,
  bearingFor,
  fitToIntensity,
  fitToSize,
  polarToXY,
  radiusToAge,
  ringLabel,
  rings,
  sweepLag,
  toBlips,
  toPercent,
} from './geometry';

const match = (over: Partial<MatchSummary>): MatchSummary => ({
  postingId: 'p-1',
  title: 'Junior Backend Engineer',
  companyName: 'Nilewave Payments',
  band: 'HOT',
  fitScore: 80,
  priority: 1,
  ageMinutes: 30,
  forStudents: false,
  ...over,
});

describe('age to radius', () => {
  it('puts a brand-new posting just outside the centre and the oldest one at the rim', () => {
    expect(ageToRadius(0)).toBeCloseTo(INNER_RADIUS);
    expect(ageToRadius(DEFAULT_MAX_AGE_MINUTES)).toBeCloseTo(OUTER_RADIUS);
  });

  it('is monotonic: fresher is always closer', () => {
    const ages = [0, 5, 30, 60, 360, 1440, 10080, 30240];
    const radii = ages.map((a) => ageToRadius(a));
    for (let i = 1; i < radii.length; i++) expect(radii[i]).toBeGreaterThan(radii[i - 1] ?? 0);
  });

  it('gives the first hours most of the disc (log scale)', () => {
    // The first day is 1/21 of a three-week window but takes over 45% of the usable radius.
    const span = OUTER_RADIUS - INNER_RADIUS;
    expect((ageToRadius(1440) - INNER_RADIUS) / span).toBeGreaterThan(0.45);
  });

  it('clamps negative and too-old ages', () => {
    expect(ageToRadius(-10)).toBeCloseTo(INNER_RADIUS);
    expect(ageToRadius(DEFAULT_MAX_AGE_MINUTES * 4)).toBeCloseTo(OUTER_RADIUS);
  });

  it('round-trips through radiusToAge', () => {
    for (const age of [10, 90, 600, 5000]) expect(radiusToAge(ageToRadius(age))).toBeCloseTo(age, 3);
  });
});

describe('fit to intensity and size', () => {
  it('maps fit 0..100 into [0.22, 1]', () => {
    expect(fitToIntensity(0)).toBeCloseTo(0.22);
    expect(fitToIntensity(100)).toBeCloseTo(1);
  });

  it('gives unscored postings the dim floor', () => {
    expect(fitToIntensity(null)).toBe(0.22);
    expect(fitToIntensity(undefined)).toBe(0.22);
    expect(fitToIntensity(Number.NaN)).toBe(0.22);
  });

  it('separates strong fits more than weak ones (convex curve)', () => {
    expect(fitToIntensity(90) - fitToIntensity(70)).toBeGreaterThan(fitToIntensity(30) - fitToIntensity(10));
  });

  it('grows blip size with fit and clamps out-of-range values', () => {
    expect(fitToSize(null)).toBe(5);
    expect(fitToSize(100)).toBeCloseTo(14);
    expect(fitToSize(150)).toBeCloseTo(14);
    expect(fitToSize(80)).toBeGreaterThan(fitToSize(40));
  });
});

describe('placement', () => {
  it('measures bearings clockwise from north with +y up', () => {
    const north = polarToXY(1, 0);
    expect(north.x).toBeCloseTo(0);
    expect(north.y).toBeCloseTo(1);
    const east = polarToXY(1, Math.PI / 2);
    expect(east.x).toBeCloseTo(1);
    expect(east.y).toBeCloseTo(0);
    expect(toPercent(0, 0)).toEqual({ left: 50, top: 50 });
    expect(toPercent(0, 1)).toEqual({ left: 50, top: 0 });
  });

  it('keeps a posting on the same bearing across renders', () => {
    expect(bearingFor('abc')).toBe(bearingFor('abc'));
    expect(bearingFor('abc')).not.toBe(bearingFor('abd'));
  });

  it('keeps each track inside its own sector', () => {
    for (const id of ['a', 'b', 'c', 'd', 'e']) {
      const b = bearingFor(id, { index: 1, count: 3 });
      expect(b).toBeGreaterThan((1 / 3) * Math.PI * 2);
      expect(b).toBeLessThan((2 / 3) * Math.PI * 2);
    }
  });

  it('reports how far behind the sweep a blip is', () => {
    expect(sweepLag(0, 0)).toBe(0);
    expect(sweepLag(0, Math.PI)).toBeCloseTo(0.5);
    expect(sweepLag(Math.PI, 0)).toBeCloseTo(0.5);
  });
});

describe('toBlips', () => {
  it('drops matches older than the window and draws dim ones first', () => {
    const blips = toBlips(
      [
        match({ postingId: 'bright', fitScore: 95, ageMinutes: 20 }),
        match({ postingId: 'dim', fitScore: 40, ageMinutes: 600 }),
        match({ postingId: 'old', fitScore: 90, ageMinutes: DEFAULT_MAX_AGE_MINUTES + 1 }),
      ],
      { trackIds: [] },
    );
    expect(blips.map((b) => b.id)).toEqual(['dim', 'bright']);
    const [dim, bright] = blips;
    expect(bright?.radius).toBeLessThan(dim?.radius ?? 0);
    expect(bright?.intensity).toBeGreaterThan(dim?.intensity ?? 1);
  });

  it('leaves ineligible matches off the scope', () => {
    const blips = toBlips([match({ postingId: 'ok' }), match({ postingId: 'filtered', band: 'INELIGIBLE' })]);
    expect(blips.map((b) => b.id)).toEqual(['ok']);
  });

  it('labels rings in hours, days and weeks', () => {
    expect(rings().map((r) => r.label)).toEqual(['1 h', '6 h', '1 d', '1 wk', '3 wk']);
    expect(ringLabel(360)).toBe('6 h');
    expect(rings(1440).map((r) => r.label)).toEqual(['1 h', '6 h', '1 d']);
  });
});
