import type { Profile } from '@/api/profile';
import type { MatchFilters } from '@/api/matching';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import type { FilterPatch } from './filters';

const t = en.matches;

export interface Chip {
  key: string;
  label: string;
  off: FilterPatch;
}

/** One chip per value in use, so a list with several job types can lose one and keep the rest. */
export function chipsOf(filters: MatchFilters, tracks: Profile['tracks'] | undefined): Chip[] {
  const chips: Chip[] = [];
  const each = (
    key: 'kind' | 'level' | 'field' | 'remote',
    values: readonly string[] | undefined,
    names: Record<string, string>,
  ) => {
    for (const v of values ?? [])
      chips.push({
        key: `${key}:${v}`,
        label: names[v] ?? v,
        off: { [key]: (values ?? []).filter((x) => x !== v).join(',') || undefined },
      });
  };
  if (filters.q) chips.push({ key: 'q', label: fmt(t.quoted, { q: filters.q }), off: { q: undefined } });
  each('kind', filters.kind, en.kinds);
  each('level', filters.seniority, en.seniorities);
  const country = filters.country?.[0];
  if (country)
    chips.push({
      key: 'country',
      label: filters.remoteAnywhere ? fmt(t.orRemote, { country }) : country,
      off: { country: undefined, anywhere: undefined },
    });
  each('remote', filters.remote, en.remote);
  each('field', filters.field, en.fields);
  if (filters.postedWithinDays) {
    const days = String(filters.postedWithinDays);
    chips.push({ key: 'days', label: t.postedWithin[days] ?? days, off: { days: undefined } });
  }
  if (filters.company) chips.push({ key: 'company', label: filters.company, off: { company: undefined } });
  if (filters.students)
    chips.push({ key: 'students', label: t.openToStudents, off: { students: undefined } });
  if (filters.salary) chips.push({ key: 'salary', label: t.withSalary, off: { salary: undefined } });
  if (filters.trackId)
    chips.push({
      key: 'track',
      label: tracks?.find((x) => x.id === filters.trackId)?.name ?? t.track,
      off: { track: undefined },
    });
  return chips;
}
