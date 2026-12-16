import { z } from 'zod';
import { request } from '@/lib/http/client';
import {
  bandSchema,
  cursorPage,
  qs,
  remotePolicySchema,
  trustSchema,
  type Band,
  type RemotePolicy,
} from './common';

/** matching-service via /api/matches/** and /api/search/**. */
export const matchSummarySchema = z.object({
  postingId: z.string(),
  title: z.string(),
  companyName: z.string(),
  location: z.string().nullish(),
  remotePolicy: remotePolicySchema.nullish(),
  band: bandSchema,
  fitScore: z.number().nullish(),
  priority: z.number().default(0),
  reason: z.string().nullish(),
  ageMinutes: z.number(),
  trackId: z.string().nullish(),
  applyChannel: z.string().nullish(),
  trust: trustSchema.default({ score: 1, flags: [] }),
  saved: z.boolean().default(false),
  cvReady: z.boolean().default(false),
});
export type MatchSummary = z.infer<typeof matchSummarySchema>;

export const signalSchema = z.object({
  key: z.string(),
  label: z.string(),
  /** Normalised signal value in [0, 1]. */
  value: z.number(),
  /** Blend weight; the weighted values sum to the fit score / 100. */
  weight: z.number(),
});
export type Signal = z.infer<typeof signalSchema>;

export const matchDetailSchema = matchSummarySchema.extend({
  eligible: z.boolean().default(true),
  ineligibleReason: z.string().nullish(),
  embeddingFit: z.number().nullish(),
  rankerScore: z.number().nullish(),
  llmFit: z.number().nullish(),
  explanation: z
    .object({
      signals: z.array(signalSchema).default([]),
      bestBullets: z
        .array(z.object({ bulletId: z.string(), text: z.string(), similarity: z.number() }))
        .default([]),
      matchedKeywords: z.array(z.string()).default([]),
      missingKeywords: z.array(z.string()).default([]),
    })
    .default({ signals: [], bestBullets: [], matchedKeywords: [], missingKeywords: [] }),
});
export type MatchDetail = z.infer<typeof matchDetailSchema>;

export const matchStatsSchema = z.object({
  today: z.partialRecord(bandSchema, z.number()).default({}),
  total: z.partialRecord(bandSchema, z.number()).default({}),
  lastScoredAt: z.string().nullish(),
});
export type MatchStats = z.infer<typeof matchStatsSchema>;

export const FEEDBACK_KINDS = ['SAVED', 'SKIPPED', 'HIDDEN', 'APPLIED'] as const;
export type FeedbackKind = (typeof FEEDBACK_KINDS)[number];

export interface MatchFilters {
  band?: Band | undefined;
  trackId?: string | undefined;
  remote?: RemotePolicy | undefined;
  minFit?: number | undefined;
  limit?: number;
}

export const matchesPage = cursorPage(matchSummarySchema);

export const matchingApi = {
  list: (filters: MatchFilters, cursor?: string | null, signal?: AbortSignal) =>
    request(
      `/matches${qs({
        band: filters.band,
        trackId: filters.trackId,
        remote: filters.remote,
        minFit: filters.minFit,
        limit: filters.limit ?? 20,
        cursor,
      })}`,
      { schema: matchesPage, signal },
    ),
  detail: (postingId: string, signal?: AbortSignal) =>
    request(`/matches/${encodeURIComponent(postingId)}`, { schema: matchDetailSchema, signal }),
  stats: (signal?: AbortSignal) => request('/matches/stats', { schema: matchStatsSchema, signal }),
  feedback: (postingId: string, kind: FeedbackKind, reason?: string) =>
    request(`/matches/${encodeURIComponent(postingId)}/feedback`, { method: 'POST', body: { kind, reason } }),
};
