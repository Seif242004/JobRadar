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

/**
 * How well a job fits, as job sites label it: from the fit score alone (FitLevel in matching-service).
 * How new the job is is shown on its own, so an older job that fits well is still a top match.
 */
export const FIT_LEVELS = ['TOP', 'GOOD', 'POSSIBLE'] as const;
export const fitLevelSchema = z.enum(FIT_LEVELS);
export type FitLevel = z.infer<typeof fitLevelSchema>;
/** The same thresholds as the server, for a reply from a server that does not send the level yet. */
export const TOP_MIN_FIT = 75;
export const GOOD_MIN_FIT = 55;
export function fitLevelOf(fitScore: number | null | undefined): FitLevel {
  if (fitScore == null) return 'POSSIBLE';
  if (fitScore >= TOP_MIN_FIT) return 'TOP';
  return fitScore >= GOOD_MIN_FIT ? 'GOOD' : 'POSSIBLE';
}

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

/** The kinds of work a person looks for (profile-service CareerField). */
export const CAREER_FIELDS = ['TECH', 'FINANCE', 'BUSINESS', 'MECHATRONICS'] as const;
export const careerFieldSchema = z.enum(CAREER_FIELDS);
export type CareerField = z.infer<typeof careerFieldSchema>;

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
