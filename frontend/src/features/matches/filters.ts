import { useSearchParams } from 'react-router';
import { fitLevelSchema, type FitLevel } from '@/api/common';
import {
  FIELDS,
  JOB_KINDS,
  MATCH_SORTS,
  REMOTE_POLICIES,
  SENIORITIES,
  type MatchFilters,
  type MatchSort,
} from '@/api/matching';
import type { en } from '@/i18n/en';

/** The list tab: one fit level, the jobs with a closing date, the saved jobs, or everything. */
export type BandView = FitLevel | 'DEADLINE' | 'SAVED' | 'HIDDEN' | 'ALL';
export const LIST_VIEWS: BandView[] = ['TOP', 'GOOD', 'POSSIBLE', 'DEADLINE', 'SAVED', 'HIDDEN', 'ALL'];

/** Links from before fit levels (notifications, bookmarks) used the freshness bands. */
const LEGACY: Record<string, BandView> = { HOT: 'TOP', WARM: 'GOOD', BACKLOG: 'POSSIBLE' };

function viewOf(raw: string | null): BandView | undefined {
  if (!raw) return undefined;
  if (raw === 'ALL' || raw === 'DEADLINE' || raw === 'SAVED' || raw === 'HIDDEN') return raw;
  return fitLevelSchema.safeParse(raw).data ?? LEGACY[raw];
}

/** Days the "Date posted" filter offers. */
export const POSTED_DAYS = ['1', '3', '7', '30'] as const;

/** URL keys for every filter except the band, so "Clear filters" knows what to drop. */
export const FILTER_KEYS = [
  'q',
  'country',
  'anywhere',
  'remote',
  'kind',
  'level',
  'field',
  'company',
  'days',
  'students',
  'salary',
  'track',
] as const;
export type FilterKey = (typeof FILTER_KEYS)[number];
export type FilterPatch = Partial<Record<FilterKey | 'band' | 'sort', string | undefined>>;

/** One-tap filters for the searches students make most. Each also widens the list to every match. */
export const PRESETS: { id: keyof typeof en.matches.presets; patch: FilterPatch }[] = [
  { id: 'students', patch: { kind: 'INTERNSHIP,WORKING_STUDENT' } },
  { id: 'graduate', patch: { kind: 'GRADUATE_PROGRAM' } },
  { id: 'remote', patch: { remote: 'REMOTE' } },
  { id: 'thisWeek', patch: { days: '7' } },
];

function listOf<T extends string>(raw: string | null, allowed: readonly T[]): T[] {
  if (!raw) return [];
  return raw
    .split(',')
    .map((v) => v.trim().toUpperCase())
    .filter((v): v is T => (allowed as readonly string[]).includes(v));
}

/** Reads the filters from the URL; unknown values are dropped rather than sent to the server. */
export function readFilters(
  params: URLSearchParams,
  usualSort?: MatchSort,
): {
  view: BandView;
  bandChosen: boolean;
  filters: MatchFilters;
} {
  const chosen = viewOf(params.get('band'));
  const view: BandView = chosen ?? 'TOP';
  const days = params.get('days');
  const country = params.get('country')?.trim();
  const sort = MATCH_SORTS.find((s) => s === params.get('sort'));
  return {
    view,
    bandChosen: chosen !== undefined,
    filters: {
      band: view === 'DEADLINE' ? 'DEADLINE' : undefined,
      fit: view === 'DEADLINE' || view === 'ALL' || view === 'SAVED' || view === 'HIDDEN' ? undefined : view,
      trackId: params.get('track') ?? undefined,
      q: params.get('q') ?? undefined,
      country: country ? [country] : [],
      remoteAnywhere: params.get('anywhere') === '1',
      remote: listOf(params.get('remote'), REMOTE_POLICIES),
      kind: listOf(params.get('kind'), JOB_KINDS),
      seniority: listOf(params.get('level'), SENIORITIES),
      field: listOf(params.get('field'), FIELDS),
      company: params.get('company') ?? undefined,
      postedWithinDays: days && (POSTED_DAYS as readonly string[]).includes(days) ? Number(days) : undefined,
      students: params.get('students') === '1',
      salary: params.get('salary') === '1',
      saved: view === 'SAVED',
      hidden: view === 'HIDDEN',
      // Under Closing soon the nearest date comes first unless the person picks another order.
      sort: sort ?? (view === 'DEADLINE' ? 'CLOSING' : usualSort === 'BEST' ? undefined : usualSort),
    },
  };
}

/** How many filters are on, not counting the tab; shown on the mobile Filters button. */
export function activeCount(params: URLSearchParams): number {
  return FILTER_KEYS.filter((k) => k !== 'anywhere' && params.get(k)).length;
}

export function presetOn(params: URLSearchParams, patch: FilterPatch): boolean {
  return Object.entries(patch).every(([k, v]) => params.get(k) === v);
}

const SORT_KEY = 'jobradar.sort';

function usualSort(): MatchSort | undefined {
  try {
    return localStorage.getItem(SORT_KEY) === 'NEWEST' ? 'NEWEST' : undefined;
  } catch {
    return undefined;
  }
}

function rememberSort(sort: MatchSort) {
  try {
    if (sort === 'BEST') localStorage.removeItem(SORT_KEY);
    else localStorage.setItem(SORT_KEY, sort);
  } catch {
    // Private mode can refuse storage; the order then lasts for this visit.
  }
}

/** Filters in the URL, so a filtered list can be bookmarked and the back button works. */
export function useMatchFilters() {
  const [params, setParams] = useSearchParams();
  const set = (patch: FilterPatch) => {
    const next = new URLSearchParams(params);
    for (const [k, v] of Object.entries(patch)) {
      if (v) next.set(k, v);
      else next.delete(k);
    }
    setParams(next, { replace: true, preventScrollReset: true });
  };
  const clear = () => {
    set(Object.fromEntries(FILTER_KEYS.map((k) => [k, undefined])));
  };
  /** The order stays for the next visit; closing dates only for this one, since that hides jobs without. */
  const setSort = (sort: MatchSort) => {
    if (sort !== 'CLOSING') rememberSort(sort);
    set({ sort });
  };
  return { params, set, setSort, clear, ...readFilters(params, usualSort()) };
}
