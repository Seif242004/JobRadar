import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';

/** "just now", "23 min ago", "4 h ago", "3 days ago": freshness is what a job seeker scans for. */
export function formatAge(ageMinutes: number): string {
  const m = Math.max(0, Math.round(ageMinutes));
  const t = en.time;
  if (m < 1) return t.justNow;
  if (m < 60) return fmt(t.minutesAgo, { n: m });
  const hours = Math.round(m / 60);
  if (hours < 48) return fmt(t.hoursAgo, { n: hours });
  const days = Math.round(m / 1440);
  return fmt(days === 1 ? t.dayAgo : t.daysAgo, { n: days });
}

export function minutesSince(iso: string, now: number = Date.now()): number {
  return Math.max(0, (now - new Date(iso).getTime()) / 60000);
}

export function formatAgeSince(iso: string, now: number = Date.now()): string {
  return formatAge(minutesSince(iso, now));
}

const dateFmt = new Intl.DateTimeFormat('en-GB', {
  day: 'numeric',
  month: 'short',
  timeZone: 'Africa/Cairo',
});
const dateTimeFmt = new Intl.DateTimeFormat('en-GB', {
  day: 'numeric',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
  timeZone: 'Africa/Cairo',
});

export const formatDate = (iso: string) => dateFmt.format(new Date(iso));
export const formatDateTime = (iso: string) => dateTimeFmt.format(new Date(iso));
