import { z } from 'zod';
import { newIdempotencyKey, request } from '@/lib/http/client';
import { cursorPage, qs, type CursorPage } from './common';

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

export const SEND_STATES = ['IN_FLIGHT', 'SENT', 'FAILED', 'UNCERTAIN'] as const;

/** ApplicationView. */
export const applicationSchema = z.object({
  id: z.string(),
  postingId: z.string(),
  cvVersionId: z.string().nullish(),
  /** EMAIL, WEB, GOOGLE_FORM, ATS or UNKNOWN. */
  channel: z.string().nullish(),
  /** Email address for EMAIL; else the apply URL. */
  target: z.string().nullish(),
  /** Where to apply by hand for non-email channels. */
  applyUrl: z.string().nullish(),
  status: applicationStatusSchema,
  coverNote: z.string().nullish(),
  createdAt: z.string(),
  updatedAt: z.string().nullish(),
  approvedAt: z.string().nullish(),
  sentAt: z.string().nullish(),
  postingTitle: z.string().nullish(),
  companyName: z.string().nullish(),
  source: z.string().nullish(),
  /** Always null today: the service does not store a fit score. */
  fitScore: z.number().nullish(),
  proposedBy: z.enum(['USER', 'AGENT', 'SYSTEM']).nullish(),
  sendState: z.enum(SEND_STATES).nullish(),
  lastSendError: z.string().nullish(),
  /** The person's own notes. Missing, not null, from a server that cannot keep them (or undo a change). */
  notes: z.string().nullable().optional(),
  interviewAt: z.string().nullish(),
});
export type Application = z.infer<typeof applicationSchema>;

export const followUpSchema = z.object({
  id: z.string(),
  applicationId: z.string(),
  dueAt: z.string(),
  status: z.enum(['SCHEDULED', 'DUE', 'DONE', 'CANCELLED']),
});

export const applicationDetailSchema = applicationSchema.extend({
  history: z
    .array(
      z.object({
        from: z.string().nullish(),
        to: z.string(),
        actor: z.string().nullish(),
        note: z.string().nullish(),
        occurredAt: z.string(),
      }),
    )
    .default([]),
  followUps: z.array(followUpSchema).default([]),
  ghostSuggested: z.boolean().default(false),
});
export type ApplicationDetail = z.infer<typeof applicationDetailSchema>;

const breakdown = z.object({
  key: z.string(),
  sent: z.number().default(0),
  responses: z.number().default(0),
  interviewsWithinWindow: z.number().default(0),
  responseRate: z.number().default(0),
});

/** StatsView. The daily cap counts emails sent today; apply-assist approvals are not capped. */
export const applicationStatsSchema = z.object({
  dailyCap: z.number(),
  approvedToday: z.number(),
  capResetsAt: z.string().nullish(),
  weekly: z
    .array(z.object({ weekStart: z.string(), applications: z.number(), responses: z.number() }))
    .default([]),
  responseRate: z.number().default(0),
  interviewsWithin21Days: z.number().default(0),
  byStatus: z.partialRecord(applicationStatusSchema, z.number()).default({}),
  sent: z.number().default(0),
  responses: z.number().default(0),
  interviewRate: z.number().default(0),
  interviewWindowDays: z.number().default(21),
  bySource: z.array(breakdown).default([]),
  byCvVersion: z.array(breakdown).default([]),
});
export type ApplicationStats = z.infer<typeof applicationStatsSchema>;

export const APPROVE_OUTCOMES = [
  'APPROVED',
  'SENT',
  'UNCHANGED',
  'SEND_FAILED',
  'SEND_UNCERTAIN',
  'CAP_REACHED',
  'NOT_FOUND',
  'NOT_APPROVABLE',
  'BLOCKED',
] as const;
export type ApproveOutcome = (typeof APPROVE_OUTCOMES)[number];

export const approveResultSchema = z.object({
  id: z.string(),
  outcome: z.enum(APPROVE_OUTCOMES).or(z.string()),
  /** The HTTP status this one would have had on its own (409 when refused). Its stage is in `application`. */
  status: z.number().nullish(),
  /** Problem type of a refusal, e.g. https://jobradar.dev/problems/gmail-not-linked. */
  type: z.string().nullish(),
  detail: z.string().nullish(),
  application: applicationSchema.nullish(),
});
export type ApproveResult = z.infer<typeof approveResultSchema>;

/** Still in the review queue after an approval run, for example an email over today's cap. */
export const stillWaiting = (r: ApproveResult) => r.application?.status === 'PROPOSED';

export const bulkApproveSchema = z.object({
  results: z.array(approveResultSchema),
  approved: z.array(z.string()).default([]),
  capReached: z.boolean().default(false),
  dailyCap: z.number().nullish(),
  approvedToday: z.number().nullish(),
  capResetsAt: z.string().nullish(),
});
export type BulkApprove = z.infer<typeof bulkApproveSchema>;

/** One application approved on its own: the view plus how the approval went. */
export const singleApproveSchema = applicationSchema.extend({
  outcome: z.string().nullish(),
  detail: z.string().nullish(),
});

export const dueFollowUpSchema = z.object({
  id: z.string(),
  applicationId: z.string(),
  postingId: z.string().nullish(),
  postingTitle: z.string().nullish(),
  companyName: z.string().nullish(),
  status: z.string(),
  sentAt: z.string().nullish(),
  dueAt: z.string(),
  daysSinceSent: z.number().nullish(),
  ghostSuggested: z.boolean().default(false),
  suggestedStatus: z.string().nullish(),
});
export type DueFollowUp = z.infer<typeof dueFollowUpSchema>;

export const gmailStatusSchema = z.object({
  linked: z.boolean(),
  linkedAt: z.string().nullish(),
  scope: z.string().nullish(),
  /** False when the server has no Google OAuth client configured. */
  configured: z.boolean().default(true),
  sender: z.string().nullish(),
});
export type GmailStatus = z.infer<typeof gmailStatusSchema>;

export const applicationsPage = cursorPage(applicationSchema);

const enc = encodeURIComponent;

export const applicationsApi = {
  list: (
    params: { status?: ApplicationStatus; limit?: number; cursor?: string | null },
    signal?: AbortSignal,
  ) =>
    request(
      `/applications${qs({ status: params.status, limit: params.limit ?? 100, cursor: params.cursor })}`,
      { schema: applicationsPage, signal },
    ),
  /** Every application, page by page: the tracker and the export must not stop at the first hundred. */
  listAll: async (signal?: AbortSignal) => {
    const items: Application[] = [];
    let cursor: string | null = null;
    // Twenty pages is two thousand applications; the limit only guards against a cursor that never ends.
    for (let page = 0; page < 20; page++) {
      const next: CursorPage<Application> = await applicationsApi.list({ cursor }, signal);
      items.push(...next.items);
      cursor = next.nextCursor ?? null;
      if (!cursor) break;
    }
    return { items, nextCursor: null };
  },
  /** The caller's application for one posting, or null when it is not tracked yet. */
  forPosting: async (postingId: string, signal?: AbortSignal) =>
    (await request(`/applications${qs({ postingId })}`, { schema: applicationsPage, signal })).items[0] ??
    null,
  /**
   * "I applied on the site": creates the application, or moves a waiting one, to APPLIED_MANUALLY and
   * schedules the follow-up. Repeating it changes nothing.
   */
  markApplied: (postingId: string, note?: string) =>
    request('/applications/applied', {
      method: 'POST',
      body: note ? { postingId, note } : { postingId },
      schema: applicationSchema,
    }),
  get: (id: string, signal?: AbortSignal) =>
    request(`/applications/${enc(id)}`, { schema: applicationDetailSchema, signal }),
  propose: (input: {
    postingId: string;
    cvVersionId?: string | null;
    channel?: string | null;
    coverNote?: string;
  }) => request('/applications', { method: 'POST', body: input, schema: applicationSchema }),
  /** Only while PROPOSED. */
  updateCoverNote: (id: string, coverNote: string) =>
    request(`/applications/${enc(id)}`, { method: 'PATCH', body: { coverNote }, schema: applicationSchema }),
  approve: (id: string) =>
    request(`/applications/${enc(id)}/approve`, {
      method: 'POST',
      schema: singleApproveSchema,
      idempotencyKey: newIdempotencyKey(),
    }),
  /** One call for the whole selection; each id gets its own outcome. Email applications are sent now. */
  approveMany: (ids: string[], idempotencyKey = newIdempotencyKey()) =>
    request('/applications/approve', {
      method: 'POST',
      body: { ids },
      schema: bulkApproveSchema,
      idempotencyKey,
    }),
  skip: (id: string) =>
    request(`/applications/${enc(id)}/skip`, { method: 'POST', schema: applicationSchema }),
  setStatus: (id: string, status: ApplicationStatus, note?: string) =>
    request(`/applications/${enc(id)}/status`, {
      method: 'POST',
      body: note ? { status, note } : { status },
      schema: applicationSchema,
    }),
  /** Takes back the last change the person made, as if it never happened. */
  undo: (id: string) =>
    request(`/applications/${enc(id)}/undo`, { method: 'POST', schema: applicationSchema }),
  saveNotes: (id: string, notes: string) =>
    request(`/applications/${enc(id)}/notes`, { method: 'PUT', body: { notes }, schema: applicationSchema }),
  /** The day really applied, for one written down later (YYYY-MM-DD). */
  appliedOn: (id: string, on: string) =>
    request(`/applications/${enc(id)}/applied-on`, {
      method: 'PUT',
      body: { on },
      schema: applicationSchema,
    }),
  /** Null when the interview is off. */
  saveInterview: (id: string, at: string | null) =>
    request(`/applications/${enc(id)}/interview`, { method: 'PUT', body: { at }, schema: applicationSchema }),
  stats: (signal?: AbortSignal) => request('/applications/stats', { schema: applicationStatsSchema, signal }),

  followUpsDue: (signal?: AbortSignal) =>
    request('/applications/follow-ups/due', { schema: z.array(dueFollowUpSchema), signal }),
  followUpDone: (id: string) =>
    request(`/applications/follow-ups/${enc(id)}/done`, { method: 'POST', schema: followUpSchema }),

  followUpLater: (id: string, days: number) =>
    request(`/applications/follow-ups/${enc(id)}/snooze`, {
      method: 'POST',
      body: { days },
      schema: followUpSchema,
    }),

  gmail: (signal?: AbortSignal) => request('/applications/gmail', { schema: gmailStatusSchema, signal }),
  /** Returns Google's consent URL; the browser goes there and Google sends it back to /settings. */
  gmailConnect: () => request('/applications/gmail/connect', { schema: z.object({ url: z.string() }) }),
  gmailDisconnect: () => request('/applications/gmail', { method: 'DELETE' }),
};

/**
 * Moves the tracker may offer from a status (the server's state machine). APPROVED and SENT are
 * reached only through approval; SENT is offered only to confirm a send whose outcome was unclear.
 */
export function nextStatuses(a: Pick<Application, 'status' | 'sendState'>): ApplicationStatus[] {
  switch (a.status) {
    case 'PROPOSED':
      return ['APPLIED_MANUALLY', 'WITHDRAWN'];
    case 'APPROVED':
      if (a.sendState === 'UNCERTAIN') return ['SENT', 'WITHDRAWN'];
      if (a.sendState === 'IN_FLIGHT' || a.sendState === 'SENT') return [];
      return ['APPLIED_MANUALLY', 'WITHDRAWN'];
    case 'SENT':
    case 'APPLIED_MANUALLY':
      return ['REPLIED', 'INTERVIEW', 'OFFER', 'REJECTED', 'GHOSTED', 'WITHDRAWN'];
    case 'REPLIED':
      return ['INTERVIEW', 'OFFER', 'REJECTED', 'WITHDRAWN'];
    case 'GHOSTED':
      return ['REPLIED', 'INTERVIEW', 'OFFER', 'REJECTED', 'WITHDRAWN'];
    case 'INTERVIEW':
      return ['OFFER', 'REJECTED', 'WITHDRAWN'];
    default:
      return [];
  }
}
