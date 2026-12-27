import type { ApplicationStatus } from './applications';
import type { MatchFilters } from './matching';

/**
 * One factory for every query key, so invalidations are typed and a mutation can target exactly
 * the lists it affects (e.g. approving invalidates applications but not matches).
 */
export const qk = {
  me: ['me'] as const,
  invites: ['invites'] as const,
  profile: ['profile'] as const,
  onboarding: ['profile', 'onboarding'] as const,
  cvPreferences: ['profile', 'cv-preferences'] as const,
  drafts: ['profile', 'drafts'] as const,
  suggestions: ['profile', 'suggestions'] as const,
  matches: {
    all: ['matches'] as const,
    list: (filters: MatchFilters) => ['matches', 'list', filters] as const,
    radar: (trackId?: string) => ['matches', 'radar', trackId ?? 'all'] as const,
    detail: (postingId: string) => ['matches', 'detail', postingId] as const,
    stats: ['matches', 'stats'] as const,
    /** The server's mark for the radar list and counts kept here; see api/opening.ts. */
    tag: ['matches', 'tag'] as const,
    facets: ['matches', 'facets'] as const,
  },
  posting: (id: string) => ['postings', id] as const,
  cv: {
    all: ['cv'] as const,
    list: (postingId?: string) => ['cv', 'list', postingId ?? 'all'] as const,
    detail: (id: string) => ['cv', 'detail', id] as const,
  },
  ats: (postingId: string) => ['ats', postingId] as const,
  applications: {
    all: ['applications'] as const,
    list: (status?: ApplicationStatus) => ['applications', 'list', status ?? 'all'] as const,
    forPosting: (postingId: string) => ['applications', 'posting', postingId] as const,
    detail: (id: string) => ['applications', 'detail', id] as const,
    stats: ['applications', 'stats'] as const,
    followUps: ['applications', 'follow-ups'] as const,
  },
  gmail: ['gmail'] as const,
  notifications: {
    all: ['notifications'] as const,
    list: ['notifications', 'list'] as const,
  },
  channels: ['channels'] as const,
  notificationPrefs: ['notifications', 'prefs'] as const,
  agent: {
    all: ['agent'] as const,
    list: ['agent', 'list'] as const,
    detail: (id: string) => ['agent', 'detail', id] as const,
  },
  llmUsage: (days: number) => ['llm', 'usage', days] as const,
  sources: ['sources'] as const,
  sourceStats: ['sources', 'stats'] as const,
  admin: {
    overview: ['admin', 'overview'] as const,
    people: (q: string) => ['admin', 'people', q] as const,
  },
};
