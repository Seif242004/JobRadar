import type { Notification } from '@/api/notifications';
import { daysUntil } from '@/lib/time';

export type DayGroup = 'today' | 'yesterday' | 'week' | 'older';

/** Newest first, split where a person would: today, yesterday, this week, before that. */
export function byDay(items: Notification[], now = Date.now()): { day: DayGroup; items: Notification[] }[] {
  const out: { day: DayGroup; items: Notification[] }[] = [];
  for (const n of items) {
    const ago = -daysUntil(n.sentAt, now);
    const day: DayGroup = ago <= 0 ? 'today' : ago === 1 ? 'yesterday' : ago < 7 ? 'week' : 'older';
    const last = out.find((g) => g.day === day);
    if (last) last.items.push(n);
    else out.push({ day, items: [n] });
  }
  return out;
}
