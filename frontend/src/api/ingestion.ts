import { z } from 'zod';
import { request } from '@/lib/http/client';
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
});
export type Posting = z.infer<typeof postingSchema>;

export const ingestionApi = {
  posting: (id: string, signal?: AbortSignal) =>
    request(`/postings/${encodeURIComponent(id)}`, { schema: postingSchema, signal }),
};
