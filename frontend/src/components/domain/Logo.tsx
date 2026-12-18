import { MARK, markPoint, trailSlices } from './mark';

const SLICES = trailSlices();
const [lineX, lineY] = markPoint(MARK.sweep, MARK.outer);
const [blipX, blipY] = markPoint(MARK.blip.bearing, MARK.blip.radius);

/**
 * JobRadar's mark: a dark tile with two range rings, one sweep with a soft afterglow and a single
 * contact just behind it. One hue on a neutral tile, so it holds up at 16px in a tab and on light
 * or dark headers. `animated` turns the sweep (the boot screen); it stays still for visitors who
 * ask for reduced motion, because the classes only animate under no-preference.
 */
export function Logo({ size = 28, animated = false }: { size?: number; animated?: boolean }) {
  return (
    <svg width={size} height={size} viewBox="0 0 32 32" aria-hidden focusable="false">
      <rect width="32" height="32" rx={MARK.tileRadius} fill="#0b1a1f" />
      <circle
        cx="16"
        cy="16"
        r={MARK.outer}
        fill="none"
        stroke="#2cc4b4"
        strokeOpacity="0.5"
        strokeWidth={MARK.stroke}
      />
      <circle
        cx="16"
        cy="16"
        r={MARK.inner}
        fill="none"
        stroke="#2cc4b4"
        strokeOpacity="0.3"
        strokeWidth={MARK.stroke}
      />
      <g className={animated ? 'mark-sweep' : undefined}>
        {SLICES.map((s) => (
          <path key={s.d} d={s.d} fill="#2cc4b4" opacity={s.opacity} />
        ))}
        <path
          d={`M16 16L${lineX} ${lineY}`}
          stroke="#5fe0d2"
          strokeWidth={MARK.stroke}
          strokeLinecap="round"
        />
      </g>
      <circle cx="16" cy="16" r="1.6" fill="#5fe0d2" />
      <circle
        cx={blipX}
        cy={blipY}
        r={MARK.blip.size}
        fill="#e8fffb"
        className={animated ? 'mark-blip' : undefined}
      />
    </svg>
  );
}
