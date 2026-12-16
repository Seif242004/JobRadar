import { z } from 'zod';
import { request } from '@/lib/http/client';
import { cursorPage, matchBandSchema, qs, type Band } from './common';

/** matching-service via /api/matches/** and /api/search/**. */
export const FEEDBACK_KINDS = ['APPLIED', 'SKIPPED', 'SAVED', 'HIDDEN'] as const;
export const feedbackKindSchema = z.enum(FEEDBACK_KINDS);
export type FeedbackKind = z.infer<typeof feedbackKindSchema>;

/** MatchSummary (list rows). */
export const matchSummarySchema = z.object({
  postingId: z.string(),
  title: z.string(),
  companyName: z.string().nullish(),
  location: z.string().nullish(),
  remotePolicy: z.string().nullish(),
  band: matchBandSchema,
  priority: z.number().default(0),
  /** 0-100; null while unscored. */
  fitScore: z.number().nullish(),
  reason: z.string().nullish(),
  ageMinutes: z.number().default(0),
  deadline: z.string().nullish(),
  trackId: z.string().nullish(),
  feedback: feedbackKindSchema.nullish(),
});
export type MatchSummary = z.infer<typeof matchSummarySchema>;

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
      reason: z.string().nullish(),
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
  newHotToday: z.number().default(0),
  total: z.number().default(0),
});
export type MatchStats = z.infer<typeof matchStatsSchema>;

/** The filters GET /matches accepts: band and track only. */
export interface MatchFilters {
  band?: Band | undefined;
  trackId?: string | undefined;
  limit?: number;
}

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
    request(
      `/matches${qs({ band: filters.band, trackId: filters.trackId, limit: filters.limit ?? 20, cursor })}`,
      { schema: matchesPage, signal },
    ),
  detail: (postingId: string, signal?: AbortSignal) =>
    request(`/matches/${encodeURIComponent(postingId)}`, { schema: matchDetailSchema, signal }),
  stats: (signal?: AbortSignal) => request('/matches/stats', { schema: matchStatsSchema, signal }),
  feedback: (postingId: string, kind: FeedbackKind) =>
    request(`/matches/${encodeURIComponent(postingId)}/feedback`, { method: 'POST', body: { kind } }),
  search: (q: string, limit = 10, signal?: AbortSignal) =>
    request(`/search/semantic${qs({ q, limit })}`, { schema: semanticSearchSchema, signal }),
};
