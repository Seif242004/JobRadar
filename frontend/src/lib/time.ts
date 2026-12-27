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
});

/** Where the person is, going by their device: quiet hours and clock times follow it. */
export const deviceZone = () => Intl.DateTimeFormat().resolvedOptions().timeZone || 'Africa/Cairo';

const DAY_MS = 86_400_000;
const dayFmt = new Intl.DateTimeFormat('en-CA', { timeZone: 'Africa/Cairo' });
/** Midnight of the day this moment falls on, so two days can be counted apart. */
const dayOf = (at: number) => Date.parse(dayFmt.format(at));

/** Whole days from today to the day of `iso`: 0 today, 1 tomorrow, negative once it has passed. */
export const daysUntil = (iso: string, now: number = Date.now()) =>
  Math.round((dayOf(Date.parse(iso)) - dayOf(now)) / DAY_MS);

/** "Closes tomorrow", "Closes in 5 days", then the date: a near deadline should not need counting. */
export function formatDeadline(iso: string, now: number = Date.now()): string {
  const t = en.time;
  const days = daysUntil(iso, now);
  if (days < 0) return fmt(t.closedOn, { date: formatDate(iso) });
  if (days === 0) return t.closesToday;
  if (days === 1) return t.closesTomorrow;
  return days <= 14 ? fmt(t.closesInDays, { n: days }) : fmt(t.closesOn, { date: formatDate(iso) });
}

const clockFmt = new Intl.DateTimeFormat('en-GB', { hour: '2-digit', minute: '2-digit' });
const weekdayFmt = new Intl.DateTimeFormat('en-GB', { weekday: 'short', day: 'numeric', month: 'short' });

/** An appointment in the person's own time: "today at 15:00", "tomorrow at 15:00", "Tue, 5 Jan at 15:00". */
export function formatWhen(iso: string, now: number = Date.now()): string {
  const at = new Date(iso);
  const time = clockFmt.format(at);
  const days = Math.round((new Date(at).setHours(0, 0, 0, 0) - new Date(now).setHours(0, 0, 0, 0)) / DAY_MS);
  if (days === 0) return fmt(en.time.todayAt, { time });
  if (days === 1) return fmt(en.time.tomorrowAt, { time });
  return fmt(en.time.dayAt, { day: weekdayFmt.format(at), time });
}

export const formatDate = (iso: string) => dateFmt.format(new Date(iso));
export const formatDateTime = (iso: string) => dateTimeFmt.format(new Date(iso));

/** What a date-and-time box takes: the person's own clock, no zone. */
export function localInput(iso: string): string {
  const at = new Date(iso);
  return new Date(at.getTime() - at.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
}
