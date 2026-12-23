import { describe, expect, it } from 'vitest';
import type { MatchSummary } from '@/api/matching';
import {
  DEFAULT_MAX_AGE_MINUTES,
  INNER_RADIUS,
  OUTER_RADIUS,
  INITIAL_MIN_SIZE,
  LABEL_LANE,
  ageToRadius,
  bearingFor,
  fitToSize,
  fitWindow,
  initialOf,
  polarToXY,
  spread,
  toBlips,
  toPercent,
  zonesFor,
  topForScope,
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

const DAY = 1440;
const WEEK = 7 * DAY;

describe('zones', () => {
  it('names the disc in words and gives each zone the same width', () => {
    const zones = zonesFor(DEFAULT_MAX_AGE_MINUTES);
    expect(zones.map((z) => z.key)).toEqual(['today', 'week', 'earlier']);
    const widths = zones.map((z) => z.outer - z.inner);
    for (const w of widths) expect(w).toBeCloseTo((OUTER_RADIUS - INNER_RADIUS) / 3);
    expect(zones[0]?.inner).toBeCloseTo(INNER_RADIUS);
    expect(zones[2]?.outer).toBeCloseTo(OUTER_RADIUS);
    expect(zones[2]?.toMinutes).toBe(DEFAULT_MAX_AGE_MINUTES);
  });

  it('drops the zones a short window never reaches', () => {
    expect(zonesFor(3 * DAY).map((z) => z.key)).toEqual(['today', 'week']);
    expect(zonesFor(3 * DAY)[1]?.toMinutes).toBe(3 * DAY);
    expect(zonesFor(DAY).map((z) => z.key)).toEqual(['today']);
  });
});

describe('age to radius', () => {
  const zones = zonesFor(DEFAULT_MAX_AGE_MINUTES);

  it('puts a brand-new posting at the inner edge and the oldest one at the rim', () => {
    expect(ageToRadius(0, zones)).toBeCloseTo(INNER_RADIUS);
    expect(ageToRadius(DEFAULT_MAX_AGE_MINUTES, zones)).toBeCloseTo(OUTER_RADIUS);
  });

  it('is monotonic: newer is always closer', () => {
    const ages = [0, 5, 60, 600, DAY, 3 * DAY, WEEK, 2 * WEEK, 3 * WEEK - 1];
    const radii = ages.map((a) => ageToRadius(a, zones));
    for (let i = 1; i < radii.length; i++) expect(radii[i]).toBeGreaterThan(radii[i - 1] ?? 0);
  });

  it('puts each age inside its own zone', () => {
    const [today, week, earlier] = zones;
    // Today eases out by a square root: twelve hours in sits about 71% of the way across.
    const todayWidth = (today?.outer ?? 0) - (today?.inner ?? 0);
    expect(ageToRadius(12 * 60, zones)).toBeCloseTo((today?.inner ?? 0) + Math.SQRT1_2 * todayWidth);
    expect(ageToRadius(DAY, zones)).toBeCloseTo(week?.inner ?? 0);
    expect(ageToRadius(WEEK, zones)).toBeCloseTo(earlier?.inner ?? 0);
  });

  it('clamps negative and too-old ages', () => {
    expect(ageToRadius(-10, zones)).toBeCloseTo(INNER_RADIUS);
    expect(ageToRadius(DEFAULT_MAX_AGE_MINUTES * 4, zones)).toBeCloseTo(OUTER_RADIUS);
  });
});

describe('window', () => {
  it('zooms to just past the oldest job, at least a week and at most the user limit', () => {
    expect(fitWindow([{ ageMinutes: 60 }], DEFAULT_MAX_AGE_MINUTES)).toBe(7 * DAY);
    expect(fitWindow([{ ageMinutes: 60 }, { ageMinutes: 4 * DAY }], DEFAULT_MAX_AGE_MINUTES)).toBe(7 * DAY);
    expect(fitWindow([{ ageMinutes: 60 }, { ageMinutes: 10 * DAY }], DEFAULT_MAX_AGE_MINUTES)).toBe(
      Math.ceil(10 * DAY * 1.1),
    );
    expect(fitWindow([{ ageMinutes: 60 }], 3 * DAY)).toBe(3 * DAY);
    expect(fitWindow([{ ageMinutes: 20 * DAY }], DEFAULT_MAX_AGE_MINUTES)).toBe(DEFAULT_MAX_AGE_MINUTES);
    expect(fitWindow([], 7 * DAY)).toBe(7 * DAY);
  });
});

describe('dot size and initial', () => {
  it('grows with fit and clamps out-of-range values', () => {
    expect(fitToSize(null)).toBe(9);
    expect(fitToSize(100)).toBeCloseTo(22);
    expect(fitToSize(150)).toBeCloseTo(22);
    expect(fitToSize(80)).toBeGreaterThan(fitToSize(40));
  });

  it('takes the first letter or digit of the company', () => {
    expect(initialOf('nilewave payments')).toBe('N');
    expect(initialOf('  (3D) Studio')).toBe('3');
    expect(initialOf(null)).toBe('');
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

  it('keeps a posting on the same bearing and out of the label lane at north', () => {
    expect(bearingFor('abc')).toBe(bearingFor('abc'));
    expect(bearingFor('abc')).not.toBe(bearingFor('abd'));
    for (const id of ['a', 'b', 'c', 'd', 'e', 'f', 'g']) {
      const b = bearingFor(id);
      expect(b).toBeGreaterThanOrEqual(LABEL_LANE);
      expect(b).toBeLessThanOrEqual(Math.PI * 2 - LABEL_LANE);
    }
  });

  it('keeps each track inside its own sector', () => {
    const usable = Math.PI * 2 - 2 * LABEL_LANE;
    for (const id of ['a', 'b', 'c', 'd', 'e']) {
      const b = bearingFor(id, { index: 1, count: 3 });
      expect(b).toBeGreaterThan(LABEL_LANE + usable / 3);
      expect(b).toBeLessThan(LABEL_LANE + (2 * usable) / 3);
    }
  });

  it('pushes dots at the same age apart without changing their age', () => {
    const points = [
      { radius: 0.5, bearing: 1 },
      { radius: 0.5, bearing: 1.01 },
      { radius: 0.5, bearing: 1.02 },
    ];
    spread(points);
    const xy = points.map((p) => polarToXY(p.radius, p.bearing));
    for (let i = 1; i < xy.length; i++) {
      const d = Math.hypot((xy[i]?.x ?? 0) - (xy[i - 1]?.x ?? 0), (xy[i]?.y ?? 0) - (xy[i - 1]?.y ?? 0));
      expect(d).toBeGreaterThan(0.07);
    }
    expect(points.every((p) => p.radius === 0.5)).toBe(true);
  });
});

describe('toBlips', () => {
  it('drops matches older than the window and draws the best fits last', () => {
    const blips = toBlips(
      [
        match({ postingId: 'top', fitScore: 95, ageMinutes: 20 }),
        match({ postingId: 'possible', fitScore: 40, ageMinutes: 600 }),
        match({ postingId: 'old', fitScore: 90, ageMinutes: DEFAULT_MAX_AGE_MINUTES + 1 }),
      ],
      { trackIds: [] },
    );
    expect(blips.map((b) => b.id)).toEqual(['possible', 'top']);
    const [possible, top] = blips;
    expect(top?.radius).toBeLessThan(possible?.radius ?? 0);
    expect(top?.level).toBe('TOP');
    expect(possible?.level).toBe('POSSIBLE');
    expect(top?.fresh).toBe(true);
  });

  it('puts the company initial only on dots big enough for it', () => {
    const [weak, strong] = toBlips([
      match({ postingId: 'strong', fitScore: 95, companyName: 'Paymob' }),
      match({ postingId: 'weak', fitScore: 30, companyName: 'Swvl' }),
    ]);
    expect(strong?.size).toBeGreaterThanOrEqual(INITIAL_MIN_SIZE);
    expect(strong?.initial).toBe('P');
    expect(weak?.initial).toBe('');
  });

  it('leaves ineligible matches off the scope', () => {
    const blips = toBlips([match({ postingId: 'ok' }), match({ postingId: 'filtered', band: 'INELIGIBLE' })]);
    expect(blips.map((b) => b.id)).toEqual(['ok']);
  });
});

describe('topForScope', () => {
  const job = (id: string, fitScore: number | null, ageMinutes: number) => ({ id, fitScore, ageMinutes });

  it('keeps at most eight dots, freshest strong fits first', () => {
    const many = Array.from({ length: 30 }, (_, i) => job(`j${i}`, 60 + i, i * 60));
    const top = topForScope(many);
    expect(top).toHaveLength(8);
    // A 95 posted now beats a 99 posted three days ago.
    const picked = topForScope([job('old', 99, 3 * 24 * 60), job('new', 95, 10)], 1);
    expect(picked[0]?.id).toBe('new');
  });

  it('puts unscored jobs last and keeps a short list as it is', () => {
    const top = topForScope([job('none', null, 1), job('scored', 50, 600)]);
    expect(top.map((m) => m.id)).toEqual(['scored', 'none']);
  });
});

describe('spreading the jobs over the disc', () => {
  it('spreads a handful of jobs around the whole disc, not in one half', () => {
    const blips = toBlips(
      Array.from({ length: 6 }, (_, i) => match({ postingId: `job-${i}`, ageMinutes: 30 + i * 20 })),
      { windowMinutes: 7 * 24 * 60 },
    );
    const bearings = blips.map((b) => b.bearing).sort((a, b) => a - b);
    const gaps = bearings.map(
      (b, i) =>
        (bearings[(i + 1) % bearings.length] ?? 0) - b + (i === bearings.length - 1 ? Math.PI * 2 : 0),
    );
    // Six evenly spread jobs leave no gap near half the circle.
    expect(Math.max(...gaps)).toBeLessThan(Math.PI * 0.75);
  });

  it('uses the width of a zone while keeping newer jobs closer to the middle', () => {
    const blips = toBlips(
      [10, 20, 30, 40].map((age) => match({ postingId: `a-${age}`, ageMinutes: age })),
      { windowMinutes: 7 * 24 * 60 },
    );
    const byAge = [...blips].sort((a, b) => a.match.ageMinutes - b.match.ageMinutes);
    const radii = byAge.map((b) => b.radius);
    expect(radii).toEqual([...radii].sort((a, b) => a - b));
    // Jobs a few minutes apart no longer pile up in a thin ring.
    expect((radii[3] ?? 0) - (radii[0] ?? 0)).toBeGreaterThan(0.2);
  });
});
