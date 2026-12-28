import { z } from 'zod';
import { request } from '@/lib/http/client';
import { ApiError } from '@/lib/http/errors';
import {
  careerFieldSchema,
  type CareerField,
  REMOTE_POLICIES,
  jobTypeSchema,
  levelSchema,
  qs,
  type RemotePolicy,
} from './common';

/** profile-service via /api/profile/** (the gateway rewrites to /profiles/**). */
export const SECTIONS = ['EXPERIENCE', 'PROJECT', 'EDUCATION', 'SKILL', 'AWARD', 'OTHER'] as const;
export const sectionSchema = z.enum(SECTIONS);
export type Section = z.infer<typeof sectionSchema>;

export const BULLET_STATUSES = ['DRAFT', 'ACTIVE', 'ARCHIVED'] as const;
export type BulletStatus = (typeof BULLET_STATUSES)[number];

/** BulletView. The profile lists every status; drafts are the ones still waiting for the user. */
export const bulletSchema = z.object({
  id: z.string(),
  section: sectionSchema,
  group: z.string().nullish(),
  text: z.string(),
  tags: z.array(z.string()).default([]),
  skills: z.array(z.string()).default([]),
  metrics: z.array(z.string()).default([]),
  priority: z.number().default(3),
  position: z.number().default(0),
  status: z.enum(BULLET_STATUSES).default('ACTIVE'),
  source: z.enum(['MANUAL', 'SEED_IMPORT', 'PDF_IMPORT', 'AGENT']).default('MANUAL'),
  updatedAt: z.string().nullish(),
});
export type Bullet = z.infer<typeof bulletSchema>;

export const isActive = (b: Pick<Bullet, 'status'>) => b.status === 'ACTIVE';
export const isDraft = (b: Pick<Bullet, 'status'>) => b.status === 'DRAFT';
export const isArchived = (b: Pick<Bullet, 'status'>) => b.status === 'ARCHIVED';

export const headerSchema = z.object({
  fullName: z.string().nullish(),
  headline: z.string().nullish(),
  email: z.string().nullish(),
  phone: z.string().nullish(),
  location: z.string().nullish(),
  links: z.array(z.object({ label: z.string(), url: z.string() })).default([]),
  education: z
    .array(
      z.object({
        school: z.string().nullish(),
        degree: z.string().nullish(),
        start: z.string().nullish(),
        end: z.string().nullish(),
        details: z.string().nullish(),
      }),
    )
    .default([]),
  languages: z.array(z.string()).default([]),
  groups: z
    .array(z.object({ name: z.string(), dates: z.string().nullish(), subtitle: z.string().nullish() }))
    .default([]),
});
export type CvHeader = z.infer<typeof headerSchema>;

const knownRemote = z
  .array(z.string())
  .default([])
  .transform((xs) => xs.filter((x): x is RemotePolicy => (REMOTE_POLICIES as readonly string[]).includes(x)));

export const preferencesSchema = z.object({
  roles: z.array(z.string()).default([]),
  levels: z.array(levelSchema).default([]),
  cities: z.array(z.string()).default([]),
  remote: knownRemote,
  jobTypes: z.array(jobTypeSchema).default([]),
  maxPostingAgeDays: z.number().default(21),
  excludeKeywords: z.array(z.string()).default([]),
  timezone: z.string().nullish(),
  dailyApplicationCap: z.number().default(10),
  /** Empty means tech. Missing from a server that does not know fields yet: the choice is then not offered. */
  fields: z.array(careerFieldSchema).optional(),
  /** The person agreed that the AI may read their CV. Missing from a server that does not ask yet. */
  aiConsent: z.boolean().optional(),
  /** Set once onboarding completed; the router gates the wizard on it. */
  onboardingCompletedAt: z.string().nullish(),
});
export type Preferences = z.infer<typeof preferencesSchema>;
export type PreferencesInput = Omit<Preferences, 'onboardingCompletedAt' | 'aiConsent'>;

export const baseCvSchema = z.object({
  id: z.string(),
  name: z.string(),
  /** Derived by the server from the track that points at this base CV. */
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
  active: z.boolean().default(true),
});
export type Track = z.infer<typeof trackSchema>;
export type TrackInput = Omit<Track, 'id'>;

export const watchItemSchema = z.object({
  id: z.string(),
  companyName: z.string(),
  careersUrl: z.string().nullish(),
  notes: z.string().nullish(),
});

/** ProfileView: header and preferences are never null (empty values on a fresh account). */
export const profileSchema = z.object({
  userId: z.string(),
  header: headerSchema,
  preferences: preferencesSchema,
  bullets: z.array(bulletSchema).default([]),
  baseCvs: z.array(baseCvSchema).default([]),
  tracks: z.array(trackSchema).default([]),
  watchlist: z.array(watchItemSchema).default([]),
  updatedAt: z.string().nullish(),
});
export type Profile = z.infer<typeof profileSchema>;

export const onboardingSchema = z.object({
  steps: z.object({
    header: z.boolean(),
    bullets: z.boolean(),
    preferences: z.boolean(),
    trackOrBaseCv: z.boolean(),
  }),
  activeBullets: z.number(),
  requiredBullets: z.number(),
  missing: z.array(z.string()).default([]),
  ready: z.boolean(),
  completed: z.boolean(),
  completedAt: z.string().nullish(),
});
export type OnboardingStatus = z.infer<typeof onboardingSchema>;

export const FLAG_KINDS = ['NEW_SKILL', 'NEW_NUMBER', 'LONGER_THAN_LIMIT'] as const;
export type FlagKind = (typeof FLAG_KINDS)[number];

/** SuggestionView. bulletId null means the suggestion adds a new bullet. */
export const suggestionSchema = z.object({
  id: z.string(),
  bulletId: z.string().nullish(),
  section: sectionSchema.nullish(),
  group: z.string().nullish(),
  originalText: z.string().nullish(),
  proposedText: z.string(),
  rationale: z.string().nullish(),
  flags: z.array(z.enum(FLAG_KINDS)).default([]),
  /** e.g. "NEW_SKILL: Kubernetes, Redis". */
  flagDetails: z.array(z.string()).default([]),
  status: z.enum(['PENDING', 'ACCEPTED', 'REJECTED', 'STALE']).or(z.string()).default('PENDING'),
  createdBy: z.string().nullish(),
  createdAt: z.string().nullish(),
  decidedAt: z.string().nullish(),
});
export type Suggestion = z.infer<typeof suggestionSchema>;

/** Splits flagDetails into the values each flag names ("NEW_SKILL: Kubernetes, Redis" -> Kubernetes, Redis). */
export function flagValues(s: Pick<Suggestion, 'flagDetails'>, kind: FlagKind): string[] {
  const prefix = `${kind}:`;
  const line = s.flagDetails.find((d) => d.startsWith(prefix));
  if (!line) return [];
  if (kind === 'LONGER_THAN_LIMIT') return [line.slice(prefix.length).trim()];
  return (
    line
      .slice(prefix.length)
      // The comma in "20,000" belongs to the number.
      .split(/,(?!\d{3}(?!\d))/)
      .map((v) => v.trim())
      .filter(Boolean)
  );
}

export const acceptedSchema = z.object({ suggestion: suggestionSchema, bullet: bulletSchema });

export const cvImportSchema = z.object({
  drafts: z.array(bulletSchema),
  duplicatesSkipped: z.number().default(0),
  detectedHeader: headerSchema.nullish(),
  headerUpdated: z.boolean().default(false),
  truncated: z.boolean().default(false),
  /** Preferences the server filled from the CV because they were empty: roles, levels, jobTypes, fields. */
  preferencesFilled: z.array(z.string()).default([]),
});
export type CvImport = z.infer<typeof cvImportSchema>;

/** What the CV suggests for search preferences. Read only: nothing is saved until the user saves. */
export const cvPreferencesSchema = z.object({
  roles: z.array(z.string()).default([]),
  levels: z.array(levelSchema).default([]),
  jobTypes: z.array(jobTypeSchema).default([]),
  stage: z.enum(['STUDENT', 'GRADUATE', 'UNKNOWN']).default('UNKNOWN'),
  graduationYear: z.number().int().nullish(),
  /** The field the CV belongs to, when its degree or skills name one. */
  fields: z.array(careerFieldSchema).default([]),
  /** The CV skills behind each suggested role. */
  evidence: z.record(z.string(), z.array(z.string())).default({}),
});
export type CvPreferences = z.infer<typeof cvPreferencesSchema>;

export const seedImportSchema = z.object({
  applied: z.boolean().default(true),
  bulletsCreated: z.number().default(0),
  draftsCreated: z.number().default(0),
  bulletsSkipped: z.number().default(0),
  headerUpdated: z.boolean().default(false),
  preferencesUpdated: z.boolean().default(false),
});

/** BulletRequest. Leave tags/skills/metrics out to let the server derive them from the text. */
export interface BulletInput {
  section: Section;
  group?: string | null;
  text: string;
  tags?: string[];
  skills?: string[];
  metrics?: string[];
  priority?: number;
}

const P = '/profile/me';
const enc = encodeURIComponent;

export const profileApi = {
  get: (signal?: AbortSignal) => request(P, { schema: profileSchema, signal }),
  saveFields: (fields: CareerField[]) =>
    request(`${P}/preferences`, { method: 'PATCH', body: { fields }, schema: preferencesSchema }),
  savePreferences: (prefs: PreferencesInput) =>
    request(`${P}/preferences`, { method: 'PATCH', body: prefs, schema: preferencesSchema }),
  /** Only the excluded words change; every other preference stays as it is. */
  saveExclusions: (excludeKeywords: string[]) =>
    request(`${P}/preferences`, { method: 'PATCH', body: { excludeKeywords }, schema: preferencesSchema }),
  /** Whether the AI may read the CV. The other saves are PATCHes too, so none of them can change this. */
  saveAiConsent: (aiConsent: boolean) =>
    request(`${P}/preferences`, { method: 'PATCH', body: { aiConsent }, schema: preferencesSchema }),
  saveHeader: (header: CvHeader) =>
    request(`${P}/header`, { method: 'PUT', body: header, schema: headerSchema }),
  preferencesFromCv: (signal?: AbortSignal) =>
    request(`${P}/preferences/from-cv`, { schema: cvPreferencesSchema, signal }),
  onboarding: (signal?: AbortSignal) => request(`${P}/onboarding`, { schema: onboardingSchema, signal }),
  /** 409 onboarding-incomplete names the missing steps; GET onboarding gives the checklist. */
  completeOnboarding: () => request(`${P}/onboarding/complete`, { method: 'POST', schema: onboardingSchema }),

  bullets: (filter: { status?: BulletStatus; section?: Section } = {}, signal?: AbortSignal) =>
    request(`${P}/bullets${qs(filter)}`, { schema: z.array(bulletSchema), signal }),
  addBullet: (input: BulletInput) =>
    request(`${P}/bullets`, { method: 'POST', body: input, schema: bulletSchema }),
  /**
   * The lines of a CV at once; ones the profile already has are skipped. Scoring the jobs against them
   * happens in the background. An older server has no such address, so there they go one by one.
   */
  addBullets: async (bullets: BulletInput[]): Promise<number> => {
    try {
      const schema = z.array(bulletSchema);
      return (await request(`${P}/bullets/batch`, { method: 'POST', body: { bullets }, schema })).length;
    } catch (error) {
      if (!(error instanceof ApiError) || (error.status !== 404 && error.status !== 405)) throw error;
    }
    for (const b of bullets) await profileApi.addBullet(b);
    return bullets.length;
  },
  /** Full replace (PUT). Works on drafts and active bullets, not archived ones. */
  updateBullet: (id: string, input: BulletInput) =>
    request(`${P}/bullets/${enc(id)}`, { method: 'PUT', body: input, schema: bulletSchema }),
  deleteBullet: (id: string) => request(`${P}/bullets/${enc(id)}`, { method: 'DELETE' }),
  archiveBullet: (id: string) =>
    request(`${P}/bullets/${enc(id)}/archive`, { method: 'POST', schema: bulletSchema }),
  restoreBullet: (id: string) =>
    request(`${P}/bullets/${enc(id)}/restore`, { method: 'POST', schema: bulletSchema }),
  reorderBullets: (ids: string[]) =>
    request(`${P}/bullets/order`, { method: 'PUT', body: { ids }, schema: z.array(bulletSchema) }),

  /** Drafts are bullets with status DRAFT (PDF import or the copilot). */
  drafts: (signal?: AbortSignal) => profileApi.bullets({ status: 'DRAFT' }, signal),
  confirmDrafts: (ids: string[]) =>
    request(`${P}/bullets/confirm`, { method: 'POST', body: { ids }, schema: z.array(bulletSchema) }),
  discardDrafts: (ids: string[]) =>
    request(`${P}/bullets/drafts${qs({ ids })}`, {
      method: 'DELETE',
      schema: z.object({ discarded: z.number() }),
    }),

  importCvPdf: (file: File) => {
    const form = new FormData();
    form.append('file', file);
    return request(`${P}/import/cv-pdf`, { method: 'POST', body: form, schema: cvImportSchema });
  },
  importV1Json: (json: unknown) =>
    request(`${P}/import`, { method: 'POST', body: json, schema: seedImportSchema }),

  suggestions: (signal?: AbortSignal) =>
    request(`${P}/suggestions${qs({ status: 'PENDING' })}`, { schema: z.array(suggestionSchema), signal }),
  acceptSuggestion: (id: string, acknowledgeFlags: boolean) =>
    request(`${P}/suggestions/${enc(id)}/accept`, {
      method: 'POST',
      body: { acknowledgeFlags },
      schema: acceptedSchema,
    }),
  rejectSuggestion: (id: string) =>
    request(`${P}/suggestions/${enc(id)}/reject`, { method: 'POST', schema: suggestionSchema }),

  createBaseCv: (input: { name: string; bulletIds: string[] }) =>
    request(`${P}/base-cvs`, { method: 'POST', body: input, schema: baseCvSchema }),
  renameBaseCv: (id: string, name: string) =>
    request(`${P}/base-cvs/${enc(id)}`, { method: 'PUT', body: { name }, schema: baseCvSchema }),
  setBaseCvBullets: (id: string, bulletIds: string[]) =>
    request(`${P}/base-cvs/${enc(id)}/bullets`, { method: 'PUT', body: { bulletIds }, schema: baseCvSchema }),
  deleteBaseCv: (id: string) => request(`${P}/base-cvs/${enc(id)}`, { method: 'DELETE' }),

  createTrack: (input: TrackInput) =>
    request(`${P}/tracks`, { method: 'POST', body: input, schema: trackSchema }),
  updateTrack: ({ id, ...input }: Track) =>
    request(`${P}/tracks/${enc(id)}`, { method: 'PUT', body: input, schema: trackSchema }),
  deleteTrack: (id: string) => request(`${P}/tracks/${enc(id)}`, { method: 'DELETE' }),
};
