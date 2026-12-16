import { z } from 'zod';
import { request } from '@/lib/http/client';
import { jobTypeSchema, levelSchema, remotePolicySchema } from './common';

/** profile-service via /api/profile/** (gateway strips to /profiles/**). */
export const SECTIONS = ['EXPERIENCE', 'PROJECTS', 'EDUCATION', 'SKILLS', 'ACTIVITIES'] as const;
export const sectionSchema = z.enum(SECTIONS);
export type Section = z.infer<typeof sectionSchema>;

export const bulletSchema = z.object({
  id: z.string(),
  section: sectionSchema,
  group: z.string().nullish(),
  text: z.string(),
  tags: z.array(z.string()).default([]),
  skills: z.array(z.string()).default([]),
  metrics: z.array(z.string()).default([]),
  priority: z.number().default(0),
  archived: z.boolean().default(false),
});
export type Bullet = z.infer<typeof bulletSchema>;

export const draftBulletSchema = z.object({
  id: z.string(),
  section: sectionSchema,
  group: z.string().nullish(),
  text: z.string(),
  source: z.enum(['CV_PDF', 'COPILOT', 'V1_IMPORT']).default('CV_PDF'),
  confidence: z.number().nullish(),
});
export type DraftBullet = z.infer<typeof draftBulletSchema>;

export const headerSchema = z.object({
  fullName: z.string().default(''),
  headline: z.string().nullish(),
  email: z.string().nullish(),
  phone: z.string().nullish(),
  location: z.string().nullish(),
  links: z.array(z.object({ label: z.string(), url: z.string() })).default([]),
  education: z
    .array(
      z.object({
        school: z.string(),
        degree: z.string().nullish(),
        start: z.string().nullish(),
        end: z.string().nullish(),
        details: z.string().nullish(),
      }),
    )
    .default([]),
  languages: z.array(z.string()).default([]),
});
export type CvHeader = z.infer<typeof headerSchema>;

export const preferencesSchema = z.object({
  roles: z.array(z.string()).default([]),
  levels: z.array(levelSchema).default([]),
  cities: z.array(z.string()).default([]),
  remote: z.array(remotePolicySchema).default([]),
  jobTypes: z.array(jobTypeSchema).default([]),
  maxPostingAgeDays: z.number().default(21),
  excludeKeywords: z.array(z.string()).default([]),
  timezone: z.string().default('Africa/Cairo'),
  dailyApplicationCap: z.number().default(10),
});
export type Preferences = z.infer<typeof preferencesSchema>;

export const baseCvSchema = z.object({
  id: z.string(),
  name: z.string(),
  trackId: z.string().nullish(),
  bulletIds: z.array(z.string()).default([]),
});
export type BaseCv = z.infer<typeof baseCvSchema>;

export const trackSchema = z.object({
  id: z.string(),
  name: z.string(),
  roles: z.array(z.string()).default([]),
  keywords: z.array(z.string()).default([]),
  baseCvId: z.string().nullish(),
});
export type Track = z.infer<typeof trackSchema>;

export const profileSchema = z.object({
  userId: z.string(),
  header: headerSchema.nullish(),
  preferences: preferencesSchema.nullish(),
  bullets: z.array(bulletSchema).default([]),
  baseCvs: z.array(baseCvSchema).default([]),
  tracks: z.array(trackSchema).default([]),
  watchlist: z.array(z.object({ companyName: z.string(), careersUrl: z.string().nullish() })).default([]),
  /** Set once the onboarding wizard finished; absent on older profiles. */
  onboardedAt: z.string().nullish(),
});
export type Profile = z.infer<typeof profileSchema>;

export const FLAG_KINDS = ['NEW_SKILL', 'NEW_NUMBER'] as const;
export const suggestionSchema = z.object({
  id: z.string(),
  bulletId: z.string(),
  before: z.string(),
  after: z.string(),
  rationale: z.string().nullish(),
  flags: z.array(z.object({ kind: z.enum(FLAG_KINDS), value: z.string() })).default([]),
});
export type Suggestion = z.infer<typeof suggestionSchema>;

export const cvImportSchema = z.object({
  drafts: z.array(draftBulletSchema),
  header: headerSchema.partial().nullish(),
});

export type BulletInput = Pick<Bullet, 'section' | 'text'> & Partial<Pick<Bullet, 'group' | 'tags'>>;

const P = '/profile/me';

export const profileApi = {
  get: (signal?: AbortSignal) => request(P, { schema: profileSchema, signal }),
  savePreferences: (prefs: Preferences) =>
    request(`${P}/preferences`, { method: 'PUT', body: prefs, schema: preferencesSchema }),
  saveHeader: (header: CvHeader) =>
    request(`${P}/header`, { method: 'PUT', body: header, schema: headerSchema }),
  completeOnboarding: () => request(`${P}/onboarding/complete`, { method: 'POST' }),

  addBullet: (input: BulletInput) =>
    request(`${P}/bullets`, { method: 'POST', body: input, schema: bulletSchema }),
  updateBullet: (id: string, patch: Partial<BulletInput> & { archived?: boolean }) =>
    request(`${P}/bullets/${encodeURIComponent(id)}`, { method: 'PATCH', body: patch, schema: bulletSchema }),
  reorderBullets: (section: string, ids: string[]) =>
    request(`${P}/bullets/order`, { method: 'PUT', body: { section, ids } }),

  drafts: (signal?: AbortSignal) =>
    request(`${P}/drafts`, { schema: z.object({ items: z.array(draftBulletSchema) }), signal }),
  confirmDraft: (id: string, edit: { text: string; section: string; group?: string | null }) =>
    request(`${P}/drafts/${encodeURIComponent(id)}/confirm`, {
      method: 'POST',
      body: edit,
      schema: bulletSchema,
    }),
  discardDraft: (id: string) => request(`${P}/drafts/${encodeURIComponent(id)}`, { method: 'DELETE' }),

  importCvPdf: (file: File) => {
    const form = new FormData();
    form.append('file', file);
    return request(`${P}/import/cv-pdf`, { method: 'POST', body: form, schema: cvImportSchema });
  },
  importV1Json: (json: unknown) =>
    request(`${P}/import`, { method: 'POST', body: json, schema: profileSchema }),

  suggestions: (signal?: AbortSignal) =>
    request(`${P}/suggestions`, { schema: z.object({ items: z.array(suggestionSchema) }), signal }),
  acceptSuggestion: (id: string, acknowledgedFlags: boolean) =>
    request(`${P}/suggestions/${encodeURIComponent(id)}/accept`, {
      method: 'POST',
      body: { acknowledgedFlags },
      schema: bulletSchema,
    }),
  rejectSuggestion: (id: string) =>
    request(`${P}/suggestions/${encodeURIComponent(id)}/reject`, { method: 'POST' }),

  createBaseCv: (input: Omit<BaseCv, 'id'>) =>
    request(`${P}/base-cvs`, { method: 'POST', body: input, schema: baseCvSchema }),
  updateBaseCv: (cv: BaseCv) =>
    request(`${P}/base-cvs/${cv.id}`, { method: 'PUT', body: cv, schema: baseCvSchema }),
  deleteBaseCv: (id: string) => request(`${P}/base-cvs/${id}`, { method: 'DELETE' }),

  createTrack: (input: Omit<Track, 'id'>) =>
    request(`${P}/tracks`, { method: 'POST', body: input, schema: trackSchema }),
  updateTrack: (track: Track) =>
    request(`${P}/tracks/${track.id}`, { method: 'PUT', body: track, schema: trackSchema }),
  deleteTrack: (id: string) => request(`${P}/tracks/${id}`, { method: 'DELETE' }),
};
