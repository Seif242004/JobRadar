import type { en } from '@/i18n/en';

/**
 * Which edition the Radar's dateline names, by the hour on the reader's own clock, so it follows
 * their time zone: morning 5 to 12, afternoon 12 to 17, evening 17 to 22, the late edition overnight.
 */
export function editionOf(hour: number): keyof typeof en.radar.kicker {
  if (hour >= 5 && hour < 12) return 'morning';
  if (hour >= 12 && hour < 17) return 'afternoon';
  if (hour >= 17 && hour < 22) return 'evening';
  return 'night';
}
