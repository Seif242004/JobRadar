import type { review } from '@/i18n/review';

/** How good a score is, in words. */
export type Band = keyof typeof review.coach.bands;
export const bandOf = (score: number): Band =>
  score >= 90 ? 'top' : score >= 75 ? 'strong' : score >= 50 ? 'fair' : 'weak';
