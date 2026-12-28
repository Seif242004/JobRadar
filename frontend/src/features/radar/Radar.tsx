import { useEffect, useMemo, useRef, useState } from 'react';
import type { MatchSummary } from '@/api/matching';
import { fitColor } from '@/components/domain/bands';
import { FitMark } from '@/components/domain/FitMark';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { formatAge } from '@/lib/time';
import { usePrefersReducedMotion } from '@/lib/useMediaQuery';
import {
  type Blip,
  DEFAULT_MAX_AGE_MINUTES,
  INNER_RADIUS,
  type Zone,
  toBlips,
  toPercent,
  zonesForMatches,
} from './geometry';
import { placeTags, tagWidth } from './labels';
import { afterglowStyle, SWEEP_PERIOD_S } from './scopeMotion';

interface RadarProps {
  matches: MatchSummary[];
  /** How far back the scope reaches (minutes); the outer zone ends here. */
  windowMinutes?: number;
  trackIds?: string[];
  /** A tap picks the job; the page shows it under the scope. */
  onSelect: (postingId: string) => void;
  /** Double-click opens the job. */
  onOpen: (postingId: string) => void;
  /** The picked job, ringed on the scope. */
  selectedId?: string | null;
  className?: string;
}

/** How many of the strongest jobs carry a name tag, besides the picked one. */
const TAGGED = 3;
/** Tag text height in pixels; the tag is this plus its padding. */
const TAG_HEIGHT = 22;
/** Company names longer than this are cut with an ellipsis in a tag. */
const TAG_NAME_MAX = 16;

/** Glowing core size in pixels: 7 for the weakest fit up to about 12 for the strongest. */
const coreSize = (b: Blip) => Math.round(7 + 0.38 * (b.size - 9));

const shortName = (name: string | null | undefined) => {
  const n = (name ?? '').trim();
  return n.length > TAG_NAME_MAX ? `${n.slice(0, TAG_NAME_MAX - 1).trimEnd()}…` : n;
};

const tagText = (m: MatchSummary) => {
  const name = shortName(m.companyName) || m.title;
  return m.fitScore === null || m.fitScore === undefined ? name : `${name} · ${Math.round(m.fitScore)}%`;
};

/** The scope's width in pixels, followed as the layout changes. */
function useWidth<T extends HTMLElement>() {
  const ref = useRef<T>(null);
  const [width, setWidth] = useState(0);
  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    setWidth(el.getBoundingClientRect().width);
    if (typeof ResizeObserver === 'undefined') return;
    const ro = new ResizeObserver((entries) => {
      const w = entries[0]?.contentRect.width;
      if (w) setWidth(w);
    });
    ro.observe(el);
    return () => ro.disconnect();
  }, []);
  return [ref, width] as const;
}

/**
 * The radar: a dark scope with rings for Today, This week and Earlier, a turning sweep, and one
 * glowing point per job that flares as the sweep passes it. Colour is the fit, closer to the middle
 * is newer. The strongest few and the picked job carry a name tag, placed so it never covers the
 * count in the middle, another dot or another tag. Every point is a real button, so tap, hover,
 * focus and screen readers all work.
 */
export function Radar({
  matches,
  windowMinutes = DEFAULT_MAX_AGE_MINUTES,
  trackIds,
  onSelect,
  onOpen,
  selectedId = null,
  className,
}: RadarProps) {
  const motion = !usePrefersReducedMotion();
  const [hovered, setHovered] = useState<string | null>(null);
  const [scopeRef, size] = useWidth<HTMLDivElement>();

  const blips = useMemo(
    () => toBlips(matches, { windowMinutes, trackIds }),
    [matches, windowMinutes, trackIds],
  );
  const zones = useMemo(() => zonesForMatches(matches, windowMinutes), [matches, windowMinutes]);
  const hoveredBlip = blips.find((b) => b.id === hovered) ?? null;
  // Focus order: strongest first (toBlips sorts weak → strong for drawing).
  const focusOrder = useMemo(() => [...blips].reverse(), [blips]);

  const tags = useMemo(() => {
    if (size <= 0) return [];
    const strongest = [...blips]
      .sort((a, b) => (b.match.fitScore ?? -1) - (a.match.fitScore ?? -1))
      .slice(0, TAGGED)
      .map((b) => b.id);
    // The picked job first, so it always gets the best spot.
    const ids = selectedId ? [selectedId, ...strongest.filter((id) => id !== selectedId)] : strongest;
    const dots = blips.map((b) => {
      const pos = toPercent(b.x, b.y);
      return { id: b.id, x: (pos.left / 100) * size, y: (pos.top / 100) * size, r: coreSize(b) / 2 + 3 };
    });
    const requests = ids.flatMap((id) => {
      const b = blips.find((x) => x.id === id);
      if (!b) return [];
      const text = tagText(b.match);
      return [{ id, text, width: tagWidth(text), height: TAG_HEIGHT, required: id === selectedId }];
    });
    const centreR = ((INNER_RADIUS - 0.03) * size) / 2;
    const placed = placeTags(dots, requests, size, centreR);
    return placed.map((p) => ({ ...p, text: requests.find((r) => r.id === p.id)?.text ?? '' }));
  }, [blips, selectedId, size]);

  return (
    <div className={cn('relative', className)}>
      <div
        ref={scopeRef}
        role="group"
        aria-label={
          blips.length === 1 ? en.radar.canvasLabelOne : fmt(en.radar.canvasLabel, { n: blips.length })
        }
        className="relative aspect-square w-full"
        onMouseLeave={() => {
          setHovered(null);
        }}
      >
        <Scope zones={zones} count={blips.length} />

        {/*
          The sweep, the glow and the tags are HTML layers on top of the SVG, not SVG animation:
          Safari on iPhone repaints an animated SVG group badly and left stray light lines across the
          disc. CSS transforms and opacity on divs run on the compositor and never repaint the scope.
        */}
        {motion && <Sweep />}

        {focusOrder.map((b) => {
          const pos = toPercent(b.x, b.y);
          const core = coreSize(b);
          const color = fitColor[b.level];
          const selected = b.id === selectedId;
          const hit = Math.max(32, core + 18);
          return (
            <button
              key={b.id}
              type="button"
              aria-label={fmt(en.radar.blipLabel, {
                title: b.match.title,
                company: b.match.companyName ?? '',
                fit: en.fitLevels[b.level],
                age: formatAge(b.match.ageMinutes),
              })}
              data-level={b.level}
              data-blip={b.id}
              aria-pressed={selected}
              className="absolute grid -translate-x-1/2 -translate-y-1/2 place-items-center rounded-full focus-visible:outline-2 focus-visible:outline-offset-0 focus-visible:outline-focus"
              style={{ left: `${pos.left}%`, top: `${pos.top}%`, width: hit, height: hit }}
              onMouseEnter={() => {
                setHovered(b.id);
              }}
              onFocus={() => {
                onSelect(b.id);
              }}
              onClick={() => {
                onSelect(b.id);
              }}
              onDoubleClick={() => {
                onOpen(b.id);
              }}
            >
              {/* The glow: flares as the sweep passes, then settles. Static when motion is off. */}
              <span
                aria-hidden
                className={cn(
                  'radar-glow pointer-events-none absolute rounded-full',
                  motion && 'radar-flare',
                )}
                style={{
                  width: core * 4.2,
                  height: core * 4.2,
                  background: `radial-gradient(circle, color-mix(in srgb, ${color} 70%, transparent) 0%, color-mix(in srgb, ${color} 22%, transparent) 38%, transparent 70%)`,
                  ...(motion ? afterglowStyle(b.bearing) : {}),
                }}
              />
              {selected && (
                <span
                  aria-hidden
                  className="pointer-events-none absolute rounded-full border-[1.5px] border-ink"
                  style={{ width: core + 12, height: core + 12 }}
                />
              )}
              <span
                aria-hidden
                className="pointer-events-none relative rounded-full"
                style={{
                  width: selected ? core + 2 : core,
                  height: selected ? core + 2 : core,
                  background: color,
                  boxShadow: `0 0 6px 1px ${color}, inset 0 0 0 1px color-mix(in srgb, white 35%, ${color})`,
                }}
              />
            </button>
          );
        })}

        {tags.map((tag) => {
          const selected = tag.id === selectedId;
          return (
            <span
              key={`tag-${tag.id}`}
              aria-hidden
              data-tag={tag.id}
              className={cn(
                'pointer-events-none absolute flex items-center rounded-md border px-2 text-[11.5px] leading-none font-semibold whitespace-nowrap transition-[left,top] duration-200',
                selected
                  ? 'border-accent bg-accent text-accent-ink'
                  : 'border-line-strong bg-raised/95 text-ink',
              )}
              style={{ left: tag.left, top: tag.top, height: TAG_HEIGHT }}
            >
              {tag.text}
            </span>
          );
        })}

        {hoveredBlip && hoveredBlip.id !== selectedId && <HoverCard blip={hoveredBlip} />}
      </div>
    </div>
  );
}

/**
 * The turning sweep: a soft wedge behind a bright leading line, cut to the ring between the middle
 * and the rim. One turn takes as long as the glow's cycle, so each point flares as the line passes.
 */
function Sweep() {
  const inner = Math.round((INNER_RADIUS - 0.03) * 1000) / 10;
  const ring = `radial-gradient(circle closest-side, transparent ${inner}%, #000 ${inner}%, #000 99%, transparent 99%)`;
  return (
    <div
      aria-hidden
      className="radar-sweep pointer-events-none absolute inset-0 rounded-full"
      style={{
        animationDuration: `${SWEEP_PERIOD_S}s`,
        background:
          'conic-gradient(from 0deg, transparent 310deg, color-mix(in srgb, var(--accent) 30%, transparent) 360deg)',
        WebkitMaskImage: ring,
        maskImage: ring,
      }}
    >
      <span className="absolute bottom-1/2 left-1/2 h-[49.5%] w-px -translate-x-1/2 bg-accent opacity-80" />
    </div>
  );
}

/** A small card next to a point under the mouse. Phones get the cards under the scope instead. */
function HoverCard({ blip }: { blip: Blip }) {
  const pos = toPercent(blip.x, blip.y);
  const right = pos.left > 55;
  const below = pos.top < 30;
  return (
    <div
      aria-hidden
      className="pointer-events-none absolute z-10 hidden w-56 rounded-md border border-line-strong bg-surface p-3 text-sm shadow-[var(--shadow-overlay)] [@media(hover:hover)]:block"
      style={{
        left: `${pos.left}%`,
        top: `${pos.top}%`,
        transform: `translate(${right ? 'calc(-100% - 16px)' : '16px'}, ${below ? '8px' : 'calc(-100% - 8px)'})`,
      }}
    >
      <p className="leading-snug font-medium text-ink">{blip.match.title}</p>
      <p className="truncate text-ink-2">{blip.match.companyName}</p>
      <p className="mt-1 flex flex-wrap items-center gap-x-2 text-xs text-ink-3">
        <FitMark level={blip.level} className="text-xs" />
        <span>{formatAge(blip.match.ageMinutes)}</span>
      </p>
    </div>
  );
}

const r4 = (v: number) => Math.round(v * 10000) / 10000;

/** The scope's face: a dark disc with a faint red core, one ring per zone, a crosshair and the count. */
function Scope({ zones, count }: { zones: Zone[]; count: number }) {
  return (
    // viewBox is the unit disc; SVG grows downwards, so every y is flipped.
    <svg
      viewBox="-1 -1 2 2"
      aria-hidden
      className="pointer-events-none absolute inset-0 size-full overflow-visible"
      data-testid="radar-svg"
    >
      <defs>
        <radialGradient id="radar-face" cx="0" cy="0" r="1" gradientUnits="userSpaceOnUse">
          <stop offset="0" stopColor="var(--accent)" stopOpacity="0.16" />
          <stop offset="0.55" stopColor="var(--accent)" stopOpacity="0.04" />
          <stop offset="1" stopColor="var(--accent)" stopOpacity="0" />
        </radialGradient>
      </defs>
      <circle
        r="0.99"
        style={{ fill: 'var(--scope-bg)', stroke: 'var(--line-strong)' }}
        strokeWidth={1}
        vectorEffect="non-scaling-stroke"
      />
      <circle r="0.99" fill="url(#radar-face)" />

      {/* The crosshair. */}
      {[0, 1].map((i) => (
        <line
          key={i}
          x1={i ? 0 : -0.99}
          y1={i ? -0.99 : 0}
          x2={i ? 0 : 0.99}
          y2={i ? 0.99 : 0}
          style={{ stroke: 'var(--line)' }}
          strokeWidth={1}
          vectorEffect="non-scaling-stroke"
          opacity={0.7}
        />
      ))}

      {/* One ring where each zone ends; Today's carries the signal colour. */}
      {zones.map((z) => (
        <circle
          key={z.key}
          r={z.outer}
          data-zone={z.key}
          fill="none"
          style={{ stroke: z.key === 'today' ? 'var(--accent)' : 'var(--line-strong)' }}
          strokeOpacity={z.key === 'today' ? 0.45 : 0.8}
          strokeDasharray={z.key === 'today' ? undefined : '0.012 0.018'}
          strokeWidth={1}
          vectorEffect="non-scaling-stroke"
        />
      ))}

      {/* Zone names sit in the clear lane at north, just inside the outer edge of each zone. */}
      {zones.map((z) => (
        <text
          key={z.key}
          x={0.02}
          y={r4(-(z.outer - 0.045))}
          textAnchor="start"
          dominantBaseline="middle"
          style={{
            // The scope is dark in both themes, so its words keep the dark theme's colours.
            fill: z.key === 'today' ? '#ffa3ae' : '#a3a3ad',
            fontSize: 0.046,
            letterSpacing: 0.006,
            fontWeight: 600,
            textTransform: 'uppercase',
          }}
        >
          {en.radar.zones[z.key]}
        </text>
      ))}

      {/* The middle: how many jobs are on the scope. */}
      <circle
        r={INNER_RADIUS - 0.03}
        style={{ fill: 'var(--surface)', stroke: 'var(--line-strong)' }}
        strokeWidth={1}
        vectorEffect="non-scaling-stroke"
      />
      <text
        y={-0.012}
        textAnchor="middle"
        dominantBaseline="middle"
        className="figure"
        style={{ fill: 'var(--ink)', fontSize: 0.13, fontWeight: 600 }}
      >
        {count}
      </text>
      <text
        y={0.095}
        textAnchor="middle"
        dominantBaseline="middle"
        style={{ fill: 'var(--ink-3)', fontSize: 0.05 }}
      >
        {count === 1 ? en.radar.centreOne : en.radar.centre}
      </text>
    </svg>
  );
}
