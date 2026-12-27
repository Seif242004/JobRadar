import { z } from 'zod';
import { newIdempotencyKey, request } from '@/lib/http/client';
import { trustSchema } from './common';

/** ingestion-service via /api/postings/**. */
export const APPLY_CHANNELS = ['EMAIL', 'WEB', 'GOOGLE_FORM', 'ATS', 'UNKNOWN'] as const;
export type ApplyChannel = (typeof APPLY_CHANNELS)[number];

/** PostingResponse. Enum fields stay strings: the service may answer UNKNOWN or a newer value. */
export const postingSchema = z.object({
  id: z.string(),
  source: z.string(),
  externalId: z.string().nullish(),
  companyName: z.string().nullish(),
  title: z.string(),
  location: z.string().nullish(),
  remotePolicy: z.string().nullish(),
  level: z.string().nullish(),
  jobType: z.string().nullish(),
  description: z.string().nullish(),
  applyUrl: z.string().nullish(),
  applyChannel: z.string().nullish(),
  applyEmail: z.string().nullish(),
  sourceUrl: z.string().nullish(),
  postedAt: z.string().nullish(),
  firstSeenAt: z.string().nullish(),
  lastSeenAt: z.string().nullish(),
  closedAt: z.string().nullish(),
  deadline: z.string().nullish(),
  trust: trustSchema.default({ score: 1, flags: [], lowTrust: false }),
  /** Addresses the posting publishes for applicants, the apply address first. */
  contactEmails: z.array(z.string()).default([]),
});
export type Posting = z.infer<typeof postingSchema>;

/** SourceHealth, worst first. Kept as strings so a newer value still renders. */
export const SOURCE_HEALTH = [
  'FAILING',
  'BLOCKED_BY_SITE',
  'BACKING_OFF',
  'PARTIAL',
  'NEEDS_SETUP',
  'WAITING',
  'OK',
  'PAUSED',
  'OFF',
] as const;
export type SourceHealth = (typeof SOURCE_HEALTH)[number];

export const sourceRunSchema = z.object({
  id: z.string(),
  sourceKey: z.string(),
  startedAt: z.string(),
  finishedAt: z.string().nullish(),
  status: z.string(),
  fetched: z.number().int().default(0),
  created: z.number().int().default(0),
  updated: z.number().int().default(0),
  closed: z.number().int().default(0),
  error: z.string().nullish(),
});
export type SourceRun = z.infer<typeof sourceRunSchema>;

/** SourceResponse from GET /sources. */
export const sourceSchema = z.object({
  key: z.string(),
  type: z.string(),
  enabled: z.boolean(),
  configured: z.boolean().default(true),
  schedule: z.string().nullish(),
  rateLimitPerMinute: z.number().int().nullish(),
  lastRunAt: z.string().nullish(),
  blockedUntil: z.string().nullish(),
  lastRun: sourceRunSchema.nullish(),
  paused: z.boolean().default(false),
  health: z.string().default('WAITING'),
  companyName: z.string().nullish(),
  /** Added by a user with Track a company, not seeded by the server's settings. */
  tracked: z.boolean().default(false),
  /** The careers page a tracked company was added from, and the addresses it lists for applicants. */
  careersPage: z.string().nullish(),
  contactEmails: z.array(z.string()).default([]),
  /** Why the server's settings switched it off: "closed" or "moved". */
  offReason: z.string().nullish(),
});
export type Source = z.infer<typeof sourceSchema>;

/** POST /postings/manual: a link, or pasted text with optional hints. */
export interface ManualPostingInput {
  url?: string;
  text?: string;
  companyName?: string;
  title?: string;
  applyUrl?: string;
}

/**
 * Sites that forbid automated reading (ingestion-service UrlPostingReader.BLOCKED_HOSTS): for these
 * the client asks for the pasted text up front and keeps the link as the apply link.
 */
export const UNREADABLE_HOSTS = [
  'linkedin.com',
  'indeed.com',
  'glassdoor.com',
  'naukrigulf.com',
  'forasna.com',
];

/** POST /api/postings/company-site: what a company's own site says about it. Nothing is stored. */
export const companySiteSchema = z.object({
  url: z.string(),
  name: z.string().nullish(),
  description: z.string().nullish(),
  contactEmails: z.array(z.string()).default([]),
});
export type CompanySite = z.infer<typeof companySiteSchema>;

/** GET /sources, unwrapped to the list itself. */
export const sourceListSchema = z.object({ items: z.array(sourceSchema) }).transform((r) => r.items);

/** GET /sources/stats (admins): what each source brings. */
export const sourceStatsSchema = z.object({
  lastRefreshAt: z.string().nullish(),
  openJobs: z.number(),
  newToday: z.number(),
  sources: z.array(z.object({ key: z.string().nullish(), openJobs: z.number(), newToday: z.number() })),
});
export type SourceStats = z.infer<typeof sourceStatsSchema>;

export const ingestionApi = {
  /** 201 new, 200 already in the catalog; the same key replays the first answer for 24 hours. */
  addManual: (input: ManualPostingInput, idempotencyKey = newIdempotencyKey()) =>
    request('/postings/manual', { method: 'POST', body: input, schema: postingSchema, idempotencyKey }),
  posting: (id: string, signal?: AbortSignal) =>
    request(`/postings/${encodeURIComponent(id)}`, { schema: postingSchema, signal }),
  sources: (signal?: AbortSignal) => request('/sources', { schema: sourceListSchema, signal }),
  sourceStats: (signal?: AbortSignal) => request('/sources/stats', { schema: sourceStatsSchema, signal }),
  /** 201 when the board is new, 200 when the server already reads it. */
  track: (url: string, companyName?: string) =>
    request('/sources/track', { method: 'POST', body: { url, companyName }, schema: sourceSchema }),
  companySite: (url: string, signal?: AbortSignal) =>
    request('/postings/company-site', { method: 'POST', body: { url }, schema: companySiteSchema, signal }),
  /** Admin only: the gateway and ingestion-service both answer 403 to anyone else. */
  setPaused: (key: string, paused: boolean) =>
    request(`/sources/${encodeURIComponent(key)}/paused`, { method: 'PUT', body: { paused } }),
};
