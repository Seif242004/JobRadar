import type { FitLevel, MatchBand } from '@/api/common';

/** CSS colour (a theme variable) for each band; the same mapping drives the radar shaders. */
export const bandColor: Record<MatchBand, string> = {
  HOT: 'var(--hot)',
  WARM: 'var(--warm)',
  BACKLOG: 'var(--backlog)',
  DEADLINE: 'var(--deadline)',
  INELIGIBLE: 'var(--ink-3)',
};

export const bandTextClass: Record<MatchBand, string> = {
  HOT: 'text-hot',
  WARM: 'text-warm',
  BACKLOG: 'text-backlog',
  DEADLINE: 'text-deadline',
  INELIGIBLE: 'text-ink-3',
};

/** Theme colour of each fit level; the word always goes with it, so colour never carries it alone. */
export const fitColor: Record<FitLevel, string> = {
  TOP: 'var(--hot)',
  GOOD: 'var(--warm)',
  POSSIBLE: 'var(--backlog)',
};

/** A job first seen less than a day ago. */
export const isNewJob = (ageMinutes: number) => ageMinutes < 24 * 60;
