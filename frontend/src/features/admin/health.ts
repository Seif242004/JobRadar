import type { Overview } from '@/api/admin';
import type { Source, SourceStats } from '@/api/ingestion';
import { plainSourceName } from '@/features/settings/sources';
import { admin as t } from '@/i18n/admin';
import { fmt } from '@/i18n/fmt';
import { formatAgeSince, minutesSince } from '@/lib/time';

export type SourceGroup = 'attention' | 'refused' | 'setup' | 'working' | 'paused' | 'off';

/** Where a source belongs on the page: what an admin might act on comes first. */
export function groupOf(source: Source): SourceGroup {
  if (source.paused || source.health === 'PAUSED') return 'paused';
  switch (source.health) {
    case 'OFF':
      return 'off';
    case 'FAILING':
    case 'BACKING_OFF':
      return 'attention';
    case 'BLOCKED_BY_SITE':
      return 'refused';
    case 'NEEDS_SETUP':
    case 'WAITING':
      return 'setup';
    default:
      return 'working';
  }
}

/** The refresh starts every hour and may take half of one; past this it has stopped. */
const REFRESH_LATE_MINUTES = 180;
const DATABASE_FULL = 0.8;
const NAMED = 3;

const names = (list: Source[]) => {
  const shown = [...new Set(list.map((s) => plainSourceName(s.key, s.companyName)))];
  const rest = shown.length - NAMED;
  return rest > 0 ? `${shown.slice(0, NAMED).join(', ')} +${String(rest)}` : shown.join(', ');
};

/** What an admin should look at now, in plain words; empty when all is well. */
export function problems(
  sources: Source[] | undefined,
  stats: SourceStats | undefined,
  overview: Overview | undefined,
): string[] {
  const found: string[] = [];
  if (stats?.lastRefreshAt && minutesSince(stats.lastRefreshAt) > REFRESH_LATE_MINUTES) {
    found.push(fmt(t.problems.refresh, { age: formatAgeSince(stats.lastRefreshAt).replace(/ ago$/, '') }));
  }
  const failing = (sources ?? []).filter((s) => !s.paused && s.health === 'FAILING');
  if (failing.length > 0) found.push(fmt(t.problems.failing, { n: failing.length, names: names(failing) }));
  if (overview && overview.databaseBytes > overview.databaseLimitBytes * DATABASE_FULL) {
    found.push(fmt(t.problems.database, { percent: percentFull(overview) }));
  }
  const paused = (sources ?? []).filter((s) => s.paused);
  if (paused.length > 0) found.push(fmt(t.problems.paused, { n: paused.length, names: names(paused) }));
  return found;
}

export const percentFull = (o: Overview) =>
  Math.min(100, Math.round((o.databaseBytes / o.databaseLimitBytes) * 100));
