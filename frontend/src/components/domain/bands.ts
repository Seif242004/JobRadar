import type { Band } from '@/api/common';

/** CSS colour (a theme variable) for each band; the same mapping drives the radar shaders. */
export const bandColor: Record<Band, string> = {
  HOT: 'var(--hot)',
  WARM: 'var(--warm)',
  BACKLOG: 'var(--backlog)',
  DEADLINE: 'var(--deadline)',
};

export const bandTextClass: Record<Band, string> = {
  HOT: 'text-hot',
  WARM: 'text-warm',
  BACKLOG: 'text-backlog',
  DEADLINE: 'text-deadline',
};
