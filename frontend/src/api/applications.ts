import { z } from 'zod';
import { newIdempotencyKey, request } from '@/lib/http/client';
import { cursorPage, qs } from './common';

/** application-service via /api/applications/**. */
export const APPLICATION_STATUSES = [
  'PROPOSED',
  'APPROVED',
  'SENT',
  'APPLIED_MANUALLY',
  'REPLIED',
  'INTERVIEW',
  'OFFER',
  'REJECTED',
  'GHOSTED',
  'WITHDRAWN',
] as const;
export const applicationStatusSchema = z.enum(APPLICATION_STATUSES);
export type ApplicationStatus = z.infer<typeof applicationStatusSchema>;

export const applicationSchema = z.object({
  id: z.string(),
  postingId: z.string(),
  cvVersionId: z.string().nullish(),
  channel: z.string().nullish(),
  target: z.string().nullish(),
  status: applicationStatusSchema,
  coverNote: z.string().nullish(),
  createdAt: z.string(),
  updatedAt: z.string().nullish(),
  approvedAt: z.string().nullish(),
  sentAt: z.string().nullish(),
  /** Denormalised for the list views so they need no extra posting lookups. */
  postingTitle: z.string().nullish(),
  companyName: z.string().nullish(),
  fitScore: z.number().nullish(),
  proposedBy: z.enum(['USER', 'AGENT', 'SYSTEM']).nullish(),
});
export type Application = z.infer<typeof applicationSchema>;

export const applicationStatsSchema = z.object({
  dailyCap: z.number(),
  approvedToday: z.number(),
  capResetsAt: z.string().nullish(),
  weekly: z
    .array(z.object({ weekStart: z.string(), applications: z.number(), responses: z.number() }))
    .default([]),
  responseRate: z.number(),
  interviewsWithin21Days: z.number(),
  byStatus: z.partialRecord(applicationStatusSchema, z.number()).default({}),
});
export type ApplicationStats = z.infer<typeof applicationStatsSchema>;

export const applicationsPage = cursorPage(applicationSchema);

export const applicationsApi = {
  list: (
    params: { status?: ApplicationStatus; limit?: number; cursor?: string | null },
    signal?: AbortSignal,
  ) =>
    request(
      `/applications${qs({ status: params.status, limit: params.limit ?? 100, cursor: params.cursor })}`,
      {
        schema: applicationsPage,
        signal,
      },
    ),
  propose: (input: {
    postingId: string;
    cvVersionId?: string | null;
    channel?: string | null;
    coverNote?: string;
  }) => request('/applications', { method: 'POST', body: input, schema: applicationSchema }),
  approve: (id: string) =>
    request(`/applications/${id}/approve`, {
      method: 'POST',
      schema: applicationSchema,
      idempotencyKey: newIdempotencyKey(),
    }),
  setStatus: (id: string, status: ApplicationStatus, note?: string) =>
    request(`/applications/${id}/status`, {
      method: 'POST',
      body: { status, note },
      schema: applicationSchema,
    }),
  stats: (signal?: AbortSignal) => request('/applications/stats', { schema: applicationStatsSchema, signal }),
};
