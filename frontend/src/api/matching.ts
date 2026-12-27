import { z } from 'zod';
import { request } from '@/lib/http/client';
import {
  cursorPage,
  fitLevelOf,
  fitLevelSchema,
  matchBandSchema,
  qs,
  type Band,
  type FitLevel,
} from './common';

/** matching-service via /api/matches/** and /api/search/**. */
export const FEEDBACK_KINDS = ['APPLIED', 'SKIPPED', 'SAVED', 'HIDDEN'] as const;
export const feedbackKindSchema = z.enum(FEEDBACK_KINDS);
export type FeedbackKind = z.infer<typeof feedbackKindSchema>;

/**
 * Matches scored before the wording changed carry the ranker's own phrase ("Embedding match with
 * 5 profile bullets"); show those in the same plain words the server now uses.
 */
export function plainReason(reason: string | null | undefined): string | null | undefined {
  if (!reason) return reason;
  const m = /^Embedding match with (\d+) profile bullets?$/.exec(reason.trim());
  if (!m) return reason;
  const n = Number(m[1]);
  return n === 0
    ? 'Close to the skills in your CV'
    : `Close to ${n} ${n === 1 ? 'line' : 'lines'} in your CV`;
}

const reasonText = z.string().nullish().transform(plainReason).optional();

/** MatchSummary (list rows). */
export const matchSummarySchema = z.object({
  postingId: z.string(),
  title: z.string(),
  companyName: z.string().nullish(),
  location: z.string().nullish(),
  remotePolicy: z.string().nullish(),
  band: matchBandSchema,
  /** Top, good or possible match; older servers leave it out, so read it through levelOf. */
  fitLevel: fitLevelSchema.nullish(),
  priority: z.number().default(0),
  /** 0-100; null while unscored. */
  fitScore: z.number().nullish(),
  reason: reasonText,
  ageMinutes: z.number().default(0),
  deadline: z.string().nullish(),
  trackId: z.string().nullish(),
  feedback: feedbackKindSchema.nullish(),
  /** Facets worked out from the posting text; see PostingFacets in matching-service. */
  kind: z.string().nullish(),
  seniority: z.string().nullish(),
  field: z.string().nullish(),
  forStudents: z.boolean().default(false),
  salary: z.string().nullish(),
  country: z.string().nullish(),
  /** The opening of the description in plain text, for the card; older servers leave it out. */
  brief: z.string().nullish(),
});
export type MatchSummary = z.infer<typeof matchSummarySchema>;

/** A match's fit level: the server's when it sends one, otherwise from the score with the same rule. */
export const levelOf = (m: Pick<MatchSummary, 'fitLevel' | 'fitScore'>): FitLevel =>
  m.fitLevel ?? fitLevelOf(m.fitScore);

const signals = z.object({
  embedding: z.number().nullish(),
  ranker: z.number().nullish(),
  llm: z.number().nullish(),
});
export type SignalKey = keyof z.infer<typeof signals>;
export const SIGNAL_KEYS: SignalKey[] = ['embedding', 'ranker', 'llm'];

/** MatchDetail: one match with the blend that produced its score. */
export const matchDetailSchema = matchSummarySchema.extend({
  level: z.string().nullish(),
  jobType: z.string().nullish(),
  postedAt: z.string().nullish(),
  firstSeenAt: z.string().nullish(),
  closed: z.boolean().default(false),
  eligible: z.boolean().default(true),
  ineligibleReason: z.string().nullish(),
  scoredAt: z.string().nullish(),
  modelVersion: z.string().nullish(),
  explanation: z
    .object({
      /** Each signal 0-100, null when it did not run. */
      signals: signals.default({}),
      /** Weights actually used (renormalised over the signals that ran). */
      weights: signals.nullish(),
      configuredWeights: signals.nullish(),
      bestBullets: z
        .array(z.object({ bulletId: z.string(), text: z.string(), similarity: z.number() }))
        .default([]),
      reason: reasonText,
      eligibility: z.unknown().optional(),
      trust: z.object({ score: z.number().nullish() }).loose().nullish(),
      degraded: z.array(z.string()).default([]),
    })
    .loose()
    .nullish(),
});
export type MatchDetail = z.infer<typeof matchDetailSchema>;

export const matchStatsSchema = z.object({
  perBand: z.partialRecord(matchBandSchema, z.number()).default({}),
  /** Matches per fit level; missing from a server that predates fit levels. */
  perFit: z.partialRecord(fitLevelSchema, z.number()).optional(),
  newHotToday: z.number().default(0),
  total: z.number().default(0),
  /** What the person saved or hid; missing from a server that cannot sort or list hidden jobs either. */
  saved: z.number().optional(),
  hidden: z.number().optional(),
});
export type MatchStats = z.infer<typeof matchStatsSchema>;

/** Facet values the server accepts, in the order the filter panel shows them. */
export const JOB_KINDS = [
  'INTERNSHIP',
  'WORKING_STUDENT',
  'GRADUATE_PROGRAM',
  'PART_TIME',
  'FULL_TIME',
  'CONTRACT',
] as const;
export type JobKind = (typeof JOB_KINDS)[number];
export const SENIORITIES = ['STUDENT', 'ENTRY', 'JUNIOR', 'MID', 'SENIOR', 'LEAD'] as const;
export type Seniority = (typeof SENIORITIES)[number];
export const FIELDS = [
  'SOFTWARE',
  'DATA_AI',
  'INFRA',
  'SECURITY',
  'QA',
  'DESIGN',
  'PRODUCT',
  'FINANCE',
  'BUSINESS',
  'MECHATRONICS',
  'OTHER',
] as const;
export type JobField = (typeof FIELDS)[number];
export const REMOTE_POLICIES = ['REMOTE', 'HYBRID', 'ONSITE'] as const;
export type RemotePolicy = (typeof REMOTE_POLICIES)[number];

export const MATCH_SORTS = ['BEST', 'NEWEST', 'CLOSING'] as const;
export type MatchSort = (typeof MATCH_SORTS)[number];

/** Everything GET /matches can filter on. Lists are alternatives; different filters all apply. */
export interface MatchFilters {
  /** Undefined lists every band. */
  band?: Band | undefined;
  /** Undefined lists every fit level. */
  fit?: FitLevel | undefined;
  trackId?: string | undefined;
  q?: string | undefined;
  country?: string[];
  remote?: RemotePolicy[];
  /** Keep remote jobs when filtering by country. */
  remoteAnywhere?: boolean;
  kind?: JobKind[];
  seniority?: Seniority[];
  field?: JobField[];
  company?: string | undefined;
  postedWithinDays?: number | undefined;
  students?: boolean;
  salary?: boolean;
  /** Only the jobs the user saved. */
  saved?: boolean;
  /** Only the jobs the user hid. */
  hidden?: boolean;
  /** Undefined is by fit and freshness. */
  sort?: MatchSort | undefined;
  limit?: number;
}

const csv = (values: readonly string[] | undefined) => (values?.length ? values.join(',') : undefined);
const flag = (on: boolean | undefined) => (on ? 'true' : undefined);

/** The query string for GET /matches, with empty filters left out. */
export function matchQuery(f: MatchFilters, cursor?: string | null) {
  return qs({
    band: f.band,
    fit: f.fit,
    trackId: f.trackId,
    q: f.q?.trim(),
    country: csv(f.country),
    remote: csv(f.remote),
    remoteAnywhere: f.country?.length ? flag(f.remoteAnywhere) : undefined,
    kind: csv(f.kind),
    seniority: csv(f.seniority),
    field: csv(f.field),
    company: f.company?.trim(),
    postedWithinDays: f.postedWithinDays,
    students: flag(f.students),
    salary: flag(f.salary),
    saved: flag(f.saved),
    hidden: flag(f.hidden),
    sort: f.sort,
    limit: f.limit ?? 20,
    cursor,
  });
}

const counts = z.record(z.string(), z.number()).default({});
/** How many matches carry each filter value. */
export const matchFacetsSchema = z.object({
  countries: counts,
  kinds: counts,
  seniorities: counts,
  fields: counts,
  remote: counts,
  companies: counts,
  forStudents: z.number().default(0),
  withSalary: z.number().default(0),
  total: z.number().default(0),
});
export type MatchFacets = z.infer<typeof matchFacetsSchema>;

export const matchesPage = cursorPage(matchSummarySchema);

export const semanticSearchSchema = z.object({
  items: z.array(
    z.object({
      postingId: z.string(),
      title: z.string(),
      companyName: z.string().nullish(),
      similarity: z.number(),
    }),
  ),
});

export const matchingApi = {
  list: (filters: MatchFilters, cursor?: string | null, signal?: AbortSignal) =>
    request(`/matches${matchQuery(filters, cursor)}`, { schema: matchesPage, signal }),
  detail: (postingId: string, signal?: AbortSignal) =>
    request(`/matches/${encodeURIComponent(postingId)}`, { schema: matchDetailSchema, signal }),
  facets: (signal?: AbortSignal) => request('/matches/facets', { schema: matchFacetsSchema, signal }),
  stats: (signal?: AbortSignal) => request('/matches/stats', { schema: matchStatsSchema, signal }),
  feedback: (postingId: string, kind: FeedbackKind) =>
    request(`/matches/${encodeURIComponent(postingId)}/feedback`, { method: 'POST', body: { kind } }),
  /** Takes back the last action, for example to unsave a match. */
  clearFeedback: (postingId: string) =>
    request(`/matches/${encodeURIComponent(postingId)}/feedback`, { method: 'DELETE' }),
  search: (q: string, limit = 10, signal?: AbortSignal) =>
    request(`/search/semantic${qs({ q, limit })}`, { schema: semanticSearchSchema, signal }),
};
