import { z } from 'zod';
import { request } from '@/lib/http/client';
import { jobTypeSchema, levelSchema, remotePolicySchema, trustSchema } from './common';

/** ingestion-service via /api/postings/**. */
export const APPLY_CHANNELS = ['ATS', 'EMAIL', 'LINK', 'LINKEDIN_ALERT', 'WUZZUF_ALERT'] as const;

export const postingSchema = z.object({
  id: z.string(),
  source: z.string(),
  externalId: z.string().nullish(),
  companyName: z.string(),
  title: z.string(),
  location: z.string().nullish(),
  remotePolicy: remotePolicySchema.nullish(),
  level: levelSchema.nullish(),
  jobType: jobTypeSchema.nullish(),
  description: z.string().default(''),
  applyUrl: z.string().nullish(),
  applyChannel: z.string().nullish(),
  applyEmail: z.string().nullish(),
  postedAt: z.string().nullish(),
  firstSeenAt: z.string(),
  closedAt: z.string().nullish(),
  deadline: z.string().nullish(),
  trust: trustSchema.default({ score: 1, flags: [] }),
});
export type Posting = z.infer<typeof postingSchema>;

export const ingestionApi = {
  posting: (id: string, signal?: AbortSignal) =>
    request(`/postings/${encodeURIComponent(id)}`, { schema: postingSchema, signal }),
};
