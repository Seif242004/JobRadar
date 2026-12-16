/**
 * Geometry of JobRadar's mark, on a 32-unit grid with the centre at (16, 16). Bearings are in
 * degrees clockwise from north, like a radar display. Shared by the Logo, the boot screen and
 * scripts/make-icons.py (which repeats these numbers), so every copy of the mark matches.
 */
export const MARK = {
  tileRadius: 7.5,
  outer: 11.5,
  inner: 6.25,
  stroke: 1.5,
  sweep: 45,
  /** How far the afterglow reaches behind the sweep line, in degrees. */
  trail: 80,
  /** The one contact: just behind the sweep, so it reads as freshly painted. */
  blip: { bearing: 22, radius: 8.6, size: 1.6 },
} as const;

export function markPoint(bearingDeg: number, r: number, cx = 16, cy = 16): [number, number] {
  const a = (bearingDeg * Math.PI) / 180;
  return [cx + r * Math.sin(a), cy - r * Math.cos(a)];
}

const n = (v: number) => Math.round(v * 100) / 100;

/** A pie slice from bearing `from` to `to` (clockwise, under 180 degrees). */
export function sectorPath(from: number, to: number, r: number, cx = 16, cy = 16): string {
  const [x0, y0] = markPoint(from, r, cx, cy);
  const [x1, y1] = markPoint(to, r, cx, cy);
  return `M${n(cx)} ${n(cy)}L${n(x0)} ${n(y0)}A${n(r)} ${n(r)} 0 0 1 ${n(x1)} ${n(y1)}Z`;
}

/**
 * The afterglow. SVG has no conic gradient, so it is nested slices that all end on the sweep
 * line: they stack into a ramp that is brightest at the line, with no seams between them.
 */
export function trailSlices(steps = 8): { d: string; opacity: number }[] {
  const start = MARK.sweep - MARK.trail;
  const step = MARK.trail / steps;
  return Array.from({ length: steps }, (_, i) => ({
    d: sectorPath(start + i * step, MARK.sweep, MARK.outer),
    opacity: n((0.07 * (i + 1)) / steps + 0.035),
  }));
}
