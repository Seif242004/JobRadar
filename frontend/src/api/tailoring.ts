import { z } from 'zod';
import { newIdempotencyKey, request, requestBlob } from '@/lib/http/client';
import { cursorPage, qs } from './common';

/** tailoring-service via /api/cv/** (the gateway rewrites to /cv-versions/**) and /api/ats/**. */
export const CV_STATUSES = ['PENDING', 'READY', 'FAILED'] as const;

/** CvVersionResponse. */
export const cvVersionSchema = z.object({
  id: z.string(),
  postingId: z.string(),
  baseCvId: z.string().nullish(),
  bulletIds: z.array(z.string()).default([]),
  headline: z.string().nullish(),
  /** 0-100. */
  atsScore: z.number().nullish(),
  matchedKeywords: z.array(z.string()).default([]),
  missingKeywords: z.array(z.string()).default([]),
  /** "/api/cv/{id}/pdf" once READY; fetched with the access token. */
  pdfUrl: z.string().nullish(),
  pageCount: z.number().nullish(),
  status: z.enum(CV_STATUSES),
  error: z.string().nullish(),
  selectionMethod: z.string().nullish(),
  trigger: z.string().nullish(),
  postingTitle: z.string().nullish(),
  companyName: z.string().nullish(),
  createdAt: z.string().nullish(),
  updatedAt: z.string().nullish(),
});
export type CvVersion = z.infer<typeof cvVersionSchema>;

export const atsComparisonSchema = z.object({
  postingId: z.string(),
  results: z.array(
    z.object({
      baseCvId: z.string(),
      name: z.string(),
      score: z.number(),
      matchedKeywords: z.array(z.string()).default([]),
      missingKeywords: z.array(z.string()).default([]),
    }),
  ),
});
export type AtsComparison = z.infer<typeof atsComparisonSchema>;

export const cvVersionsPage = cursorPage(cvVersionSchema);

/** POST /api/cv-plan: the AI's plan for one CV and one job. 503 when no AI model is set up. */
export const cvPlanSchema = z.object({
  skills: z.array(z.object({ label: z.string(), items: z.array(z.string()) })),
  entries: z.array(z.object({ key: z.string(), order: z.array(z.number().int()) })),
  summary: z.string().nullish(),
  model: z.string().nullish(),
  notes: z.array(z.string()).default([]),
});
export type CvPlan = z.infer<typeof cvPlanSchema>;

export interface CvPlanRequest {
  job: { title: string; company: string; text: string };
  cv: {
    summary: string;
    skills: { label: string; items: string[] }[];
    entries: { key: string; heading: string; bullets: string[] }[];
  };
}

/** POST /api/cv-line: AI wordings of one CV line. 503 when there is no AI, or none kept to the facts. */
export const cvLineSchema = z.object({ options: z.array(z.string()), model: z.string().nullish() });
export interface CvLineRequest {
  kind: 'BULLET' | 'SUMMARY';
  text: string;
  /** The role or project the line stands under. */
  title?: string;
}

/** POST /api/cold-email: an AI draft of a cold e-mail about one job. 503 when no AI model is set up. */
export const coldEmailSchema = z.object({
  subject: z.string(),
  body: z.string(),
  model: z.string().nullish(),
});
export type ColdEmail = z.infer<typeof coldEmailSchema>;

export interface ColdEmailRequest {
  job: { title: string; company: string; text: string };
  sender: { name: string; headline: string; summary: string; skills: string[]; highlights: string[] };
  company: { note: string } | null;
}

/** A CV laid out as sections, which the demo draws in place of the server's tailored PDF. */
export type CvRenderSection =
  | {
      kind: 'entries';
      title: string;
      entries: { title: string; dates?: string; subtitle?: string; bullets: string[] }[];
    }
  | { kind: 'skills'; title: string; rows: string[] }
  | { kind: 'lines'; title: string; lines: string[] };

export interface CvRenderRequest {
  name: string;
  headline?: string;
  contacts: { text: string; url?: string }[];
  sections: CvRenderSection[];
  filename?: string;
}

const POLL_MS = 1500;
const POLL_LIMIT_MS = 120_000;

function wait(ms: number, signal?: AbortSignal) {
  return new Promise<void>((resolve, reject) => {
    const t = setTimeout(resolve, ms);
    signal?.addEventListener(
      'abort',
      () => {
        clearTimeout(t);
        reject(new DOMException('Aborted', 'AbortError'));
      },
      { once: true },
    );
  });
}

export const tailoringApi = {
  /** 201 READY, 202 PENDING (poll), or 200 replaying an earlier request with the same key. */
  tailor: (postingId: string, baseCvId?: string | null, idempotencyKey = newIdempotencyKey()) =>
    request('/cv', {
      method: 'POST',
      body: baseCvId ? { postingId, baseCvId } : { postingId },
      schema: cvVersionSchema,
      idempotencyKey,
    }),
  /** Tailors and, if the service answered PENDING, polls until READY or FAILED. */
  async tailorAndWait(postingId: string, baseCvId?: string | null, signal?: AbortSignal) {
    let version = await tailoringApi.tailor(postingId, baseCvId);
    const started = Date.now();
    while (version.status === 'PENDING' && Date.now() - started < POLL_LIMIT_MS) {
      await wait(POLL_MS, signal);
      version = await tailoringApi.get(version.id, signal);
    }
    return version;
  },
  list: (params: { postingId?: string; limit?: number; cursor?: string | null } = {}, signal?: AbortSignal) =>
    request(`/cv${qs({ postingId: params.postingId, limit: params.limit ?? 50, cursor: params.cursor })}`, {
      schema: cvVersionsPage,
      signal,
    }),
  get: (id: string, signal?: AbortSignal) =>
    request(`/cv/${encodeURIComponent(id)}`, { schema: cvVersionSchema, signal }),
  pdf: (id: string) => requestBlob(`/cv/${encodeURIComponent(id)}/pdf`),
  /** Reads the CV that is sent and stores nothing. */
  cvPlan: (body: CvPlanRequest, signal?: AbortSignal) =>
    request('/cv-plan', { method: 'POST', body, schema: cvPlanSchema, signal }),
  /** Sends this line and its title, and stores nothing. */
  cvLine: (body: CvLineRequest, signal?: AbortSignal) =>
    request('/cv-line', { method: 'POST', body, schema: cvLineSchema, signal }),
  coldEmail: (body: ColdEmailRequest, signal?: AbortSignal) =>
    request('/cold-email', { method: 'POST', body, schema: coldEmailSchema, signal }),
  ats: (postingId: string, signal?: AbortSignal) =>
    request(`/ats/${encodeURIComponent(postingId)}`, { schema: atsComparisonSchema, signal }),
};
