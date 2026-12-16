import type { CSSProperties } from 'react';
import { SWEEP_PERIOD_MS } from './geometry';

export const SWEEP_PERIOD_S = SWEEP_PERIOD_MS / 1000;

const r2 = (v: number) => Math.round(v * 10000) / 10000;

/**
 * Inline style that makes a blip flare as the sweep passes its bearing (radians, clockwise from
 * north) and fade over the rest of the turn. The negative delay lines the start of the keyframes
 * up with the moment the line reaches it.
 */
export function afterglowStyle(bearing: number): CSSProperties {
  const turn = (((bearing / (Math.PI * 2)) % 1) + 1) % 1;
  return {
    animationDuration: `${SWEEP_PERIOD_S}s`,
    animationDelay: `${r2((turn - 1) * SWEEP_PERIOD_S)}s`,
  };
}
