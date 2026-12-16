import type { Application } from '@/api/applications';
import type { AgentMessage, ConversationSummary } from '@/api/agent';
import type { Channel, Notification, NotificationPrefs } from '@/api/notifications';
import type { DraftBullet, Profile, Suggestion } from '@/api/profile';
import type { CvVersion } from '@/api/tailoring';
import type { User } from '@/api/identity';
import { mockId } from './random';
import {
  SEED_CHANNELS,
  SEED_NOTIFICATION_PREFS,
  SEED_SUGGESTIONS,
  seedApplications,
  seedConversations,
  seedCvVersions,
  seedNotifications,
  seedPostings,
  seedProfile,
  type MockPosting,
} from './seed';

/** The in-memory backend behind the MSW handlers. `resetDb()` rebuilds it from the seed. */

export const DEMO_USER_ID = mockId('usr', 1);
export const INVITE_CODE = 'RADAR-2027';

interface Db {
  /** The mock keeps no passwords: any email with a 10+ character password signs in. */
  users: Map<string, User>;
  profiles: Map<string, Profile>;
  accessTokens: Map<string, string>;
  refreshTokens: Map<string, string>;
  postings: MockPosting[];
  hidden: Set<string>;
  saved: Set<string>;
  drafts: DraftBullet[];
  suggestions: Suggestion[];
  cvVersions: CvVersion[];
  applications: Application[];
  approvedToday: number;
  notifications: Notification[];
  channels: Channel[];
  notificationPrefs: NotificationPrefs;
  conversations: Map<string, { summary: ConversationSummary; messages: AgentMessage[] }>;
  seq: number;
}

function build(): Db {
  const postings = seedPostings();
  const demo = {
    id: DEMO_USER_ID,
    email: 'demo@example.com',
    displayName: 'Demo Student',
    role: 'USER' as const,
    createdAt: new Date().toISOString(),
  };
  return {
    users: new Map([[demo.email, demo]]),
    profiles: new Map([[DEMO_USER_ID, seedProfile(DEMO_USER_ID, true)]]),
    accessTokens: new Map(),
    refreshTokens: new Map(),
    postings,
    hidden: new Set(),
    saved: new Set([postings[2]!.id]),
    drafts: [],
    suggestions: SEED_SUGGESTIONS.map((s) => ({ ...s, flags: [...s.flags] })),
    cvVersions: seedCvVersions(postings),
    applications: seedApplications(postings),
    approvedToday: 2,
    notifications: seedNotifications(postings),
    channels: SEED_CHANNELS.map((c) => ({ ...c })),
    notificationPrefs: { ...SEED_NOTIFICATION_PREFS },
    conversations: new Map(seedConversations(postings).map((c) => [c.summary.id, c])),
    seq: 1000,
  };
}

export let db: Db = build();

export function resetDb() {
  db = build();
}

export function nextId(prefix: string): string {
  db.seq += 1;
  return mockId(prefix, db.seq);
}

export function issueTokens(userId: string) {
  const accessToken = `mock-access.${userId}.${crypto.randomUUID()}`;
  const refreshToken = `mock-refresh.${userId}.${crypto.randomUUID()}`;
  db.accessTokens.set(accessToken, userId);
  db.refreshTokens.set(refreshToken, userId);
  return { accessToken, refreshToken, expiresIn: 900, tokenType: 'Bearer' };
}

/** Accepts tokens it issued; after a page reload the map is empty, so the embedded user id is trusted. */
export function userIdForAccess(token: string | null): string | null {
  if (!token) return null;
  const known = db.accessTokens.get(token);
  if (known) return known;
  return null;
}

export function userIdForRefresh(token: string): string | null {
  const known = db.refreshTokens.get(token);
  if (known) return known;
  // Survive a page reload in mock mode: the seed has no record of earlier tokens.
  const match = /^mock-refresh\.([^.]+)\./.exec(token);
  if (match && !db.refreshTokens.size) return db.profiles.has(match[1]!) ? match[1]! : DEMO_USER_ID;
  return null;
}

export function profileFor(userId: string): Profile {
  let p = db.profiles.get(userId);
  if (!p) {
    p = seedProfile(userId, true);
    db.profiles.set(userId, p);
  }
  return p;
}
