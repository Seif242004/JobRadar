import { z } from 'zod';

/** `{"items": [...], "nextCursor": "..."}`: cursor pagination as the starter's CursorPage emits it. */
export const cursorPage = <T extends z.ZodType>(item: T) =>
  z.object({ items: z.array(item), nextCursor: z.string().nullish() });

export interface CursorPage<T> {
  items: T[];
  nextCursor?: string | null;
}

export const isoDate = z.string().min(1);
export const id = z.string().min(1);

/** The bands the UI shows as tabs and rings. */
export const BANDS = ['HOT', 'WARM', 'BACKLOG', 'DEADLINE'] as const;
export const bandSchema = z.enum(BANDS);
export type Band = z.infer<typeof bandSchema>;

/** matching-service also answers INELIGIBLE (hard filter failed); the UI keeps those out of tabs. */
export const MATCH_BANDS = [...BANDS, 'INELIGIBLE'] as const;
export const matchBandSchema = z.enum(MATCH_BANDS);
export type MatchBand = z.infer<typeof matchBandSchema>;
export const isShownBand = (b: MatchBand): b is Band => b !== 'INELIGIBLE';

/** What the user can ask for in preferences (profile-service RemotePolicy without UNKNOWN). */
export const REMOTE_POLICIES = ['REMOTE', 'HYBRID', 'ONSITE'] as const;
export const remotePolicySchema = z.enum(REMOTE_POLICIES);
export type RemotePolicy = z.infer<typeof remotePolicySchema>;

export const LEVELS = ['INTERN', 'JUNIOR', 'MID', 'SENIOR', 'LEAD'] as const;
export const levelSchema = z.enum(LEVELS);
export type Level = z.infer<typeof levelSchema>;

export const JOB_TYPES = [
  'FULL_TIME',
  'PART_TIME',
  'INTERNSHIP',
  'WORKING_STUDENT',
  'CONTRACT',
  'FREELANCE',
] as const;
export const jobTypeSchema = z.enum(JOB_TYPES);
export type JobType = z.infer<typeof jobTypeSchema>;

/** ingestion-service trust signals (TrustAssessment). */
export const trustSchema = z.object({
  score: z.number(),
  flags: z.array(z.string()).default([]),
  lowTrust: z.boolean().default(false),
});
export type Trust = z.infer<typeof trustSchema>;

/** Builds a query string, skipping empty values. Arrays repeat the key. */
export function qs(
  params: Record<string, string | number | boolean | null | undefined | readonly string[]>,
): string {
  const sp = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v === undefined || v === null || v === '') continue;
    if (Array.isArray(v)) {
      for (const item of v as readonly string[]) sp.append(k, item);
      continue;
    }
    sp.set(k, String(v));
  }
  const s = sp.toString();
  return s ? `?${s}` : '';
}

/** Label for an enum value the backend may extend: the known label, else the raw value humanised. */
export function labelOf(labels: Record<string, string>, value: string | null | undefined): string | null {
  if (!value) return null;
  return labels[value] ?? value.charAt(0) + value.slice(1).toLowerCase().replaceAll('_', ' ');
}
