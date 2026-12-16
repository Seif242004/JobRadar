import { useEffect, useMemo, useRef, useState } from 'react';
import type { MatchSummary } from '@/api/matching';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { formatAge } from '@/lib/time';
import { usePrefersReducedMotion } from '@/lib/useMediaQuery';
import {
  type Blip,
  DEFAULT_MAX_AGE_MINUTES,
  RADAR_COLORS,
  rgbCss,
  rings as ringsFor,
  toBlips,
  toPercent,
} from './geometry';
import { RadarGl, supportsWebGL2 } from './RadarGl';
import { ScopeBackdrop } from './ScopeBackdrop';
import { afterglowStyle } from './scopeMotion';

interface RadarProps {
  matches: MatchSummary[];
  maxAgeMinutes?: number;
  trackIds?: string[];
  onOpen: (postingId: string) => void;
  /** Force the SVG renderer (tests, or when WebGL fails at runtime). */
  forceFallback?: boolean;
  className?: string;
}

/**
 * The radar. A canvas (WebGL2) or an SVG draws the scope; on top sits a layer of real buttons,
 * one per blip, so hover, click, focus and screen readers work the same with either renderer.
 */
export function Radar({
  matches,
  maxAgeMinutes = DEFAULT_MAX_AGE_MINUTES,
  trackIds,
  onOpen,
  forceFallback,
  className,
}: RadarProps) {
  const reducedMotion = usePrefersReducedMotion();
  const [glFailed, setGlFailed] = useState(false);
  const useGl = !forceFallback && !glFailed && supportsWebGL2();
  const [active, setActive] = useState<string | null>(null);

  const blips = useMemo(
    () => toBlips(matches, { maxAgeMinutes, trackIds }),
    [matches, maxAgeMinutes, trackIds],
  );
  const ringList = useMemo(() => ringsFor(maxAgeMinutes), [maxAgeMinutes]);
  const activeBlip = blips.find((b) => b.id === active) ?? null;
  // Focus order: strongest first (toBlips sorts dim → bright for drawing).
  const focusOrder = useMemo(() => [...blips].reverse(), [blips]);

  return (
    <div className={cn('relative', className)}>
      <div
        role="group"
        aria-label={fmt(en.radar.canvasLabel, { n: blips.length })}
        className="relative aspect-square w-full rounded-full"
        onMouseLeave={() => {
          setActive(null);
        }}
      >
        {useGl ? (
          <GlScope
            blips={blips}
            rings={ringList.map((r) => r.radius)}
            highlightId={active}
            motion={!reducedMotion}
            onFail={() => {
              setGlFailed(true);
            }}
          />
        ) : (
          <SvgScope
            blips={blips}
            rings={ringList.map((r) => r.radius)}
            highlightId={active}
            motion={!reducedMotion}
          />
        )}

        {ringList.map((r) => (
          <span
            key={r.ageMinutes}
            aria-hidden
            className="pointer-events-none absolute text-[11px] leading-none text-[#7d838b] tabular"
            style={{ left: '50%', top: `${(1 - r.radius) * 50}%`, transform: 'translate(5px, 4px)' }}
          >
            {r.label}
          </span>
        ))}

        {focusOrder.map((b) => {
          const pos = toPercent(b.x, b.y);
          return (
            <button
              key={b.id}
              type="button"
              aria-label={fmt(en.radar.blipLabel, {
                title: b.match.title,
                company: b.match.companyName ?? '',
                fit:
                  b.match.fitScore === null || b.match.fitScore === undefined
                    ? '–'
                    : Math.round(b.match.fitScore),
                age: formatAge(b.match.ageMinutes),
              })}
              data-band={b.band}
              className="absolute size-7 -translate-x-1/2 -translate-y-1/2 rounded-full focus-visible:outline-2 focus-visible:outline-offset-0 focus-visible:outline-[#6fd3a4]"
              style={{ left: `${pos.left}%`, top: `${pos.top}%` }}
              onMouseEnter={() => {
                setActive(b.id);
              }}
              onFocus={() => {
                setActive(b.id);
              }}
              onBlur={() => {
                setActive((a) => (a === b.id ? null : a));
              }}
              onClick={() => {
                onOpen(b.id);
              }}
            />
          );
        })}

        {activeBlip && <BlipCard blip={activeBlip} />}
      </div>
    </div>
  );
}

function BlipCard({ blip }: { blip: Blip }) {
  const pos = toPercent(blip.x, blip.y);
  const right = pos.left > 55;
  const below = pos.top < 30;
  return (
    <div
      aria-hidden
      className="pointer-events-none absolute z-10 w-56 rounded-md border border-line-strong bg-surface p-3 text-sm shadow-[var(--shadow-overlay)]"
      style={{
        left: `${pos.left}%`,
        top: `${pos.top}%`,
        transform: `translate(${right ? 'calc(-100% - 14px)' : '14px'}, ${below ? '8px' : 'calc(-100% - 8px)'})`,
      }}
    >
      <p className="font-medium text-ink">{blip.match.title}</p>
      <p className="text-ink-2">{blip.match.companyName}</p>
      <p className="mt-1 flex items-center gap-2 text-ink-3 tabular">
        <span
          aria-hidden
          className="size-2 rounded-full"
          style={{ background: rgbCss(RADAR_COLORS[blip.band]) }}
        />
        {en.bands[blip.band]}
        {blip.match.fitScore !== null && blip.match.fitScore !== undefined && (
          <span>{fmt(en.matches.fit, { n: Math.round(blip.match.fitScore) })}</span>
        )}
        <span>{formatAge(blip.match.ageMinutes)}</span>
      </p>
    </div>
  );
}

interface ScopeProps {
  blips: Blip[];
  rings: number[];
  highlightId: string | null;
}

function GlScope({
  blips,
  rings,
  highlightId,
  motion,
  onFail,
}: ScopeProps & { motion: boolean; onFail: () => void }) {
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const rendererRef = useRef<RadarGl | null>(null);
  // Keep the latest callback without re-creating the GL context when the parent re-renders.
  const onFailRef = useRef(onFail);
  useEffect(() => {
    onFailRef.current = onFail;
  }, [onFail]);
  const initial = useRef({ blips, rings, highlightId, motion });

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    let renderer: RadarGl;
    try {
      renderer = new RadarGl(canvas);
    } catch (error) {
      console.warn('[radar] WebGL2 renderer failed, using SVG', error);
      onFailRef.current();
      return;
    }
    rendererRef.current = renderer;
    const first = initial.current;
    renderer.setRings(first.rings);
    renderer.setBlips(first.blips, first.highlightId);
    renderer.start(first.motion);
    const ro = new ResizeObserver(([entry]) => {
      if (entry) renderer.resize(entry.contentRect.width, Math.min(window.devicePixelRatio || 1, 2));
    });
    ro.observe(canvas);
    const onLost = (e: Event) => {
      e.preventDefault();
      onFailRef.current();
    };
    canvas.addEventListener('webglcontextlost', onLost);
    return () => {
      ro.disconnect();
      canvas.removeEventListener('webglcontextlost', onLost);
      renderer.dispose();
      rendererRef.current = null;
    };
  }, []);

  useEffect(() => {
    rendererRef.current?.setRings(rings);
  }, [rings]);
  useEffect(() => {
    rendererRef.current?.setBlips(blips, highlightId);
  }, [blips, highlightId]);
  useEffect(() => {
    rendererRef.current?.start(motion);
  }, [motion]);

  return <canvas ref={canvasRef} aria-hidden className="absolute inset-0 size-full" />;
}

/**
 * The fallback: same geometry, drawn as SVG. The sweep turns with CSS and each contact flares as
 * it passes, like the WebGL scope; with reduced motion the face is still and contacts stay lit.
 */
export function SvgScope({ blips, rings, highlightId, motion = false }: ScopeProps & { motion?: boolean }) {
  // y is flipped: SVG grows downwards, the unit disc grows upwards.
  return (
    <svg viewBox="-1 -1 2 2" aria-hidden className="absolute inset-0 size-full" data-testid="radar-svg">
      <ScopeBackdrop rings={rings} motion={motion} idPrefix="radar" />
      {blips.map((b) => {
        const color = rgbCss(RADAR_COLORS[b.band]);
        const r = (b.size / 2) * 0.0042;
        const highlighted = b.id === highlightId;
        return (
          <g key={b.id} transform={`translate(${b.x} ${-b.y})`} data-blip={b.id}>
            <g
              className={motion ? 'scope-afterglow' : undefined}
              style={motion ? afterglowStyle(b.bearing) : undefined}
            >
              <circle r={r * 1.9} fill={color} opacity={b.intensity * 0.14} />
              <circle r={highlighted ? r * 1.3 : r} fill={color} opacity={0.5 + 0.5 * b.intensity} />
            </g>
            {highlighted && (
              <circle r={r * 2.4} fill="none" stroke="#fff" strokeOpacity="0.85" strokeWidth="0.005" />
            )}
          </g>
        );
      })}
    </svg>
  );
}
