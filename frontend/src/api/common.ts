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

export const BANDS = ['HOT', 'WARM', 'BACKLOG', 'DEADLINE'] as const;
export const bandSchema = z.enum(BANDS);
export type Band = z.infer<typeof bandSchema>;

export const REMOTE_POLICIES = ['REMOTE', 'HYBRID', 'ONSITE'] as const;
export const remotePolicySchema = z.enum(REMOTE_POLICIES);
export type RemotePolicy = z.infer<typeof remotePolicySchema>;

export const LEVELS = ['INTERN', 'JUNIOR', 'MID', 'SENIOR'] as const;
export const levelSchema = z.enum(LEVELS);
export type Level = z.infer<typeof levelSchema>;

export const JOB_TYPES = ['FULL_TIME', 'PART_TIME', 'INTERNSHIP', 'CONTRACT'] as const;
export const jobTypeSchema = z.enum(JOB_TYPES);
export type JobType = z.infer<typeof jobTypeSchema>;

export const trustSchema = z.object({
  score: z.number(),
  flags: z.array(z.string()).default([]),
});
export type Trust = z.infer<typeof trustSchema>;

/** Builds a query string, skipping empty values. */
export function qs(params: Record<string, string | number | boolean | null | undefined>): string {
  const sp = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v === undefined || v === null || v === '') continue;
    sp.set(k, String(v));
  }
  const s = sp.toString();
  return s ? `?${s}` : '';
}
