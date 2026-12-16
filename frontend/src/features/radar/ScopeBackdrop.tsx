import { SCOPE_COLORS, rgbCss } from './geometry';
import { SWEEP_PERIOD_S } from './scopeMotion';

/**
 * The instrument face of the SVG radar, in unit-disc coordinates (viewBox -1 -1 2 2, y down):
 * hairline range rings, faint bearing spokes every 30 degrees, a tick scale on the rim and, when
 * motion is allowed, a sweep line with a fading afterglow. Shared by the radar's SVG fallback and
 * the landing page, so both look like the WebGL scope.
 */

const TRAIL_DEG = 70;
const TRAIL_STEPS = 18;
const r2 = (v: number) => Math.round(v * 10000) / 10000;

function at(bearingDeg: number, r: number): [number, number] {
  const a = (bearingDeg * Math.PI) / 180;
  return [r2(Math.sin(a) * r), r2(-Math.cos(a) * r)];
}

/** Rim ticks: short every 5 degrees, longer every 30. Built once. */
const TICKS = Array.from({ length: 72 }, (_, i) => {
  const deg = i * 5;
  const major = deg % 30 === 0;
  const [x1, y1] = at(deg, major ? 0.935 : 0.965);
  const [x2, y2] = at(deg, 0.99);
  return { key: deg, x1, y1, x2, y2, major };
});

const SPOKES = Array.from({ length: 6 }, (_, i) => {
  const deg = i * 30;
  const [x1, y1] = at(deg, 0.99);
  const [x2, y2] = at(deg + 180, 0.99);
  return { key: deg, x1, y1, x2, y2, axis: deg % 90 === 0 };
});

/**
 * The afterglow behind a sweep line pointing north: nested slices that all end on the line, so
 * they add up to a smooth ramp with no seams. CSS turns the group; nothing re-renders.
 */
const TRAIL = Array.from({ length: TRAIL_STEPS }, (_, i) => {
  const from = -TRAIL_DEG + (i * TRAIL_DEG) / TRAIL_STEPS;
  const [x0, y0] = at(from, 1);
  return `M0 0L${x0} ${y0}A1 1 0 0 1 0 -1Z`;
});

export function ScopeBackdrop({
  rings,
  motion,
  idPrefix,
}: {
  rings: readonly number[];
  motion: boolean;
  /** Keeps gradient ids unique when two scopes share a page. */
  idPrefix: string;
}) {
  const bg = rgbCss(SCOPE_COLORS.background);
  const line = rgbCss(SCOPE_COLORS.ring);
  const sweep = rgbCss(SCOPE_COLORS.sweep);
  return (
    <>
      <defs>
        <radialGradient id={`${idPrefix}-vignette`}>
          <stop offset="0%" stopColor="#fff" stopOpacity="0.035" />
          <stop offset="100%" stopColor="#fff" stopOpacity="0" />
        </radialGradient>
        <clipPath id={`${idPrefix}-disc`}>
          <circle r="0.995" />
        </clipPath>
      </defs>
      <circle r="1" fill={bg} />
      <circle r="1" fill={`url(#${idPrefix}-vignette)`} />
      <g stroke={line} fill="none" vectorEffect="non-scaling-stroke">
        {SPOKES.map((s) => (
          <line
            key={s.key}
            x1={s.x1}
            y1={s.y1}
            x2={s.x2}
            y2={s.y2}
            strokeWidth={1}
            strokeOpacity={s.axis ? 0.75 : 0.35}
            vectorEffect="non-scaling-stroke"
          />
        ))}
        {rings.map((r) => (
          <circle key={r} r={r} strokeWidth={1} vectorEffect="non-scaling-stroke" />
        ))}
        {TICKS.map((t) => (
          <line
            key={t.key}
            x1={t.x1}
            y1={t.y1}
            x2={t.x2}
            y2={t.y2}
            strokeWidth={1}
            strokeOpacity={t.major ? 1 : 0.6}
            vectorEffect="non-scaling-stroke"
          />
        ))}
        <circle r="0.995" strokeWidth={1.5} vectorEffect="non-scaling-stroke" />
      </g>
      {motion && (
        <g clipPath={`url(#${idPrefix}-disc)`}>
          <g className="scope-turn" style={{ animationDuration: `${SWEEP_PERIOD_S}s` }}>
            {TRAIL.map((d) => (
              <path key={d} d={d} fill={sweep} opacity={0.013} />
            ))}
            <line
              x1="0"
              y1="0"
              x2="0"
              y2="-1"
              stroke={sweep}
              strokeOpacity="0.8"
              strokeWidth={1.25}
              vectorEffect="non-scaling-stroke"
            />
          </g>
        </g>
      )}
      <circle r="0.012" fill={sweep} />
    </>
  );
}
