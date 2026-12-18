import { useMemo, useState } from 'react';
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
import { SWEEP_PERIOD_S } from './scopeMotion';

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


/**
 * Where to put the baseline so a capital or digit sits in the middle of its circle. SVG's
 * dominant-baseline "central" centres the font's em box, which has room for descenders below, so
 * capitals end up high (most visibly in Safari and Chrome on iPhone). Figtree's and JetBrains
 * Mono's capitals are about 0.7 em tall, so the baseline goes 0.35 em below the centre.
 */
const CAP_HEIGHT = 0.7;
const capCentre = (fontSize: number) => r4((fontSize * CAP_HEIGHT) / 2);

/**
 * Unit-disc length of one CSS pixel at the phone size the scope is drawn for. Dots are sized in
 * pixels there and grow a little with the scope on wider screens.
 */
const PX = 1 / 170;

/**
 * The radar: one SVG in the theme's own colours, with a layer of real buttons on top (one per job)
 * so tap, hover, focus and screen readers all work. Zones are named in words, newer is closer to
 * the middle, colour is the fit and the biggest dots carry the company's initial.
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

  const blips = useMemo(
    () => toBlips(matches, { windowMinutes, trackIds }),
    [matches, windowMinutes, trackIds],
  );
  const zones = useMemo(() => zonesForMatches(matches, windowMinutes), [matches, windowMinutes]);
  const hoveredBlip = blips.find((b) => b.id === hovered) ?? null;
  // Focus order: strongest first (toBlips sorts weak → strong for drawing).
  const focusOrder = useMemo(() => [...blips].reverse(), [blips]);

  return (
    <div className={cn('relative', className)}>
      <div
        role="group"
        aria-label={fmt(en.radar.canvasLabel, { n: blips.length })}
        className="relative aspect-square w-full"
        onMouseLeave={() => {
          setHovered(null);
        }}
      >
        <Scope blips={blips} zones={zones} selectedId={selectedId} hoveredId={hovered} />

        {/*
          The sweep and the pings are HTML layers on top of the SVG, not SVG animation: Safari on
          iPhone repaints an animated SVG group badly and left stray light lines across the disc.
          A CSS transform on a div runs on the compositor and never repaints the scope.
        */}
        {motion && <Sweep />}
        {motion &&
          blips
            .filter((b) => b.fresh)
            .map((b) => {
              const pos = toPercent(b.x, b.y);
              const diameter = b.size * PX * 50;
              return (
                <span
                  key={`ping-${b.id}`}
                  aria-hidden
                  className="radar-ping pointer-events-none absolute -translate-x-1/2 -translate-y-1/2 rounded-full"
                  style={{
                    left: `${pos.left}%`,
                    top: `${pos.top}%`,
                    width: `${diameter}%`,
                    height: `${diameter}%`,
                    background: fitColor[b.level],
                  }}
                />
              );
            })}

        {focusOrder.map((b) => {
          const pos = toPercent(b.x, b.y);
          const hit = Math.max(30, b.size + 12);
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
              aria-pressed={b.id === selectedId}
              className="absolute -translate-x-1/2 -translate-y-1/2 rounded-full focus-visible:outline-2 focus-visible:outline-offset-0 focus-visible:outline-focus"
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
            />
          );
        })}

        {hoveredBlip && hoveredBlip.id !== selectedId && <HoverCard blip={hoveredBlip} />}
      </div>
    </div>
  );
}

/**
 * The turning sweep: a soft wedge that fades in behind a thin line, cut to the ring between the
 * middle circle and the rim. Pure CSS, so the browser turns it without redrawing anything.
 */
function Sweep() {
  const inner = Math.round((INNER_RADIUS - 0.03) * 1000) / 10;
  const ring = `radial-gradient(circle closest-side, transparent ${inner}%, #000 ${inner}%, #000 99%, transparent 99%)`;
  return (
    <div
      aria-hidden
      className="radar-sweep pointer-events-none absolute inset-0 rounded-full"
      style={{
        animationDuration: `${SWEEP_PERIOD_S * 1.5}s`,
        background:
          'conic-gradient(from 0deg, transparent 300deg, color-mix(in srgb, var(--accent) 20%, transparent) 360deg)',
        WebkitMaskImage: ring,
        maskImage: ring,
      }}
    >
      <span className="absolute bottom-1/2 left-1/2 h-[49.5%] w-px -translate-x-1/2 bg-accent opacity-35" />
    </div>
  );
}

/** A small label next to a dot under the mouse. Phones get the card under the scope instead. */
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

function Scope({
  blips,
  zones,
  selectedId,
  hoveredId,
}: {
  blips: Blip[];
  zones: Zone[];
  selectedId: string | null;
  hoveredId: string | null;
}) {
  const outerFirst = [...zones].reverse();
  return (
    // viewBox is the unit disc; SVG grows downwards, so every y is flipped.
    <svg
      viewBox="-1 -1 2 2"
      aria-hidden
      className="pointer-events-none absolute inset-0 size-full overflow-visible"
      data-testid="radar-svg"
    >
      <circle
        r="0.99"
        style={{ fill: 'var(--surface)', stroke: 'var(--line-strong)' }}
        strokeWidth={1}
        vectorEffect="non-scaling-stroke"
      />

      {/* Zones, outer first so each inner one paints over the last. Today carries the signal tint. */}
      {outerFirst.map((z) => (
        <g key={z.key} data-zone={z.key}>
          <circle
            r={z.outer}
            style={{
              fill: z.key === 'earlier' ? 'transparent' : 'var(--raised)',
              fillOpacity: 0.6,
              stroke: 'var(--line)',
            }}
            strokeWidth={1}
            vectorEffect="non-scaling-stroke"
          />
          {z.key === 'today' && (
            <circle
              r={z.outer}
              style={{ fill: 'var(--accent-soft)', stroke: 'var(--accent)' }}
              fillOpacity={0.7}
              strokeOpacity={0.35}
              strokeWidth={1}
              vectorEffect="non-scaling-stroke"
            />
          )}
        </g>
      ))}

      {/* Zone names sit in the clear lane at north, just inside the outer edge of each zone. */}
      {zones.map((z) => (
        <text
          key={z.key}
          x={0}
          y={r4(-(z.outer - 0.05))}
          textAnchor="middle"
          dominantBaseline="middle"
          style={{
            fill: z.key === 'today' ? 'var(--accent-strong)' : 'var(--ink-3)',
            fontSize: 0.05,
            letterSpacing: 0.006,
            fontWeight: 600,
            textTransform: 'uppercase',
          }}
        >
          {en.radar.zones[z.key]}
        </text>
      ))}

      {blips.map((b) => {
        const color = fitColor[b.level];
        const r = (b.size / 2) * PX;
        const selected = b.id === selectedId;
        const hovered = b.id === hoveredId;
        const drawn = selected ? r * 1.15 : r;
        return (
          <g
            key={b.id}
            transform={`translate(${r4(b.x)} ${r4(-b.y)})`}
            data-blip={b.id}
            data-fresh={b.fresh || undefined}
          >
            <circle
              r={drawn}
              style={{ fill: color, stroke: 'var(--surface)' }}
              strokeWidth={1.5}
              vectorEffect="non-scaling-stroke"
              opacity={b.level === 'POSSIBLE' && !selected ? 0.8 : 1}
            />
            {b.initial && (
              <text
                textAnchor="middle"
                y={capCentre(drawn * 1.1)}
                style={{ fill: 'var(--accent-ink)', fontSize: r4(drawn * 1.1), fontWeight: 700 }}
              >
                {b.initial}
              </text>
            )}
            {(selected || hovered) && (
              <circle
                r={drawn + 0.028}
                fill="none"
                style={{ stroke: selected ? 'var(--ink)' : 'var(--ink-3)' }}
                strokeWidth={selected ? 2 : 1.25}
                vectorEffect="non-scaling-stroke"
              />
            )}
          </g>
        );
      })}

      {/* The middle: how many jobs are on the scope. */}
      <circle
        r={INNER_RADIUS - 0.03}
        style={{ fill: 'var(--surface)', stroke: 'var(--line-strong)' }}
        strokeWidth={1}
        vectorEffect="non-scaling-stroke"
      />
      <text
        y={r4(-0.015 + capCentre(0.13))}
        textAnchor="middle"
        className="figure"
        style={{ fill: 'var(--ink)', fontSize: 0.13, fontWeight: 600 }}
      >
        {blips.length}
      </text>
      <text
        y={0.095}
        textAnchor="middle"
        dominantBaseline="middle"
        style={{ fill: 'var(--ink-3)', fontSize: 0.05 }}
      >
        {blips.length === 1 ? en.radar.centreOne : en.radar.centre}
      </text>
    </svg>
  );
}
