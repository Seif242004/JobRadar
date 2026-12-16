import { z } from 'zod';
import { newIdempotencyKey, request, requestBlob } from '@/lib/http/client';
import { qs } from './common';

/** tailoring-service via /api/cv/** (→ /cv-versions/**) and /api/ats/**. */
export const cvVersionSchema = z.object({
  id: z.string(),
  postingId: z.string(),
  baseCvId: z.string().nullish(),
  bulletIds: z.array(z.string()).default([]),
  atsScore: z.number().nullish(),
  pdfUrl: z.string().nullish(),
  status: z.enum(['PENDING', 'READY', 'FAILED']).default('READY'),
  createdAt: z.string().nullish(),
  postingTitle: z.string().nullish(),
  companyName: z.string().nullish(),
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

export const tailoringApi = {
  tailor: (postingId: string, baseCvId?: string | null) =>
    request('/cv', {
      method: 'POST',
      body: { postingId, baseCvId: baseCvId ?? null },
      schema: cvVersionSchema,
      idempotencyKey: newIdempotencyKey(),
    }),
  list: (postingId?: string, signal?: AbortSignal) =>
    request(`/cv${qs({ postingId })}`, { schema: z.object({ items: z.array(cvVersionSchema) }), signal }),
  get: (id: string, signal?: AbortSignal) => request(`/cv/${id}`, { schema: cvVersionSchema, signal }),
  pdf: (id: string) => requestBlob(`/cv/${id}/pdf`),
  ats: (postingId: string, signal?: AbortSignal) =>
    request(`/ats/${encodeURIComponent(postingId)}`, { schema: atsComparisonSchema, signal }),
};
