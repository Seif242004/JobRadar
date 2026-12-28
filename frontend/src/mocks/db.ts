import type { Application, DueFollowUp } from '@/api/applications';
import type { AgentMessage, ConversationSummary } from '@/api/agent';
import type { Channel, Notification, NotificationPrefs } from '@/api/notifications';
import type { Profile, Suggestion } from '@/api/profile';
import type { CvVersion } from '@/api/tailoring';
import type { Invite, User } from '@/api/identity';
import type { Source } from '@/api/ingestion';
import { mockId } from './random';
import {
  STUDENTS,
  seedApplications,
  seedChannels,
  seedFollowUps,
  seedConversations,
  seedCvVersions,
  seedNotificationPrefs,
  seedNotifications,
  seedPostings,
  seedProfile,
  seedSources,
  seedSuggestions,
  type MockPosting,
} from './seed';
import { chosenField } from './chosenField';
import type { Student } from './students/types';

/** The in-memory backend behind the MSW handlers. `resetDb()` rebuilds it from the seed. */

export const DEMO_USER_ID = mockId('usr', 1);
export const INVITE_CODE = 'RADAR-2027';

interface Db {
  /** Whose JobRadar the demo shows. */
  cast: Student;
  /** The mock keeps no passwords: any email with a 10+ character password signs in. */
  users: Map<string, User>;
  profiles: Map<string, Profile>;
  accessTokens: Map<string, string>;
  refreshTokens: Map<string, string>;
  postings: MockPosting[];
  /** Latest feedback kind per posting (matching-service keeps the newest). */
  feedback: Map<string, string>;
  suggestions: Suggestion[];
  cvVersions: CvVersion[];
  /** CV versions still PENDING, with the time they turn READY. */
  pendingCv: Map<string, number>;
  applications: Application[];
  /** Application emails sent today; the daily cap counts these only. */
  approvedToday: number;
  gmailLinked: boolean;
  followUps: DueFollowUp[];
  telegramBinds: Map<string, { polls: number; createdAt: number }>;
  notifications: Notification[];
  channels: Channel[];
  /** GET /sources: one of each state the Settings page shows. */
  sources: Source[];
  /** One-time invite codes, newest first. */
  invites: Invite[];
  notificationPrefs: NotificationPrefs;
  conversations: Map<string, { summary: ConversationSummary; messages: AgentMessage[] }>;
  seq: number;
}

function build(): Db {
  const cast = STUDENTS[chosenField()];
  const postings = seedPostings(cast);
  const applications = seedApplications(postings, cast);
  const demo = {
    id: DEMO_USER_ID,
    email: 'demo@example.com',
    displayName: cast.person.name,
    // Each demo browser is its own JobRadar install, so its visitor is also its operator.
    roles: ['USER', 'ADMIN'],
    createdAt: new Date().toISOString(),
    lastLoginAt: new Date().toISOString(),
  };
  return {
    cast,
    users: new Map([[demo.email, demo]]),
    profiles: new Map([[DEMO_USER_ID, seedProfile(DEMO_USER_ID, true, cast)]]),
    accessTokens: new Map(),
    refreshTokens: new Map(),
    postings,
    feedback: new Map([[postings[2]!.id, 'SAVED']]),
    suggestions: seedSuggestions(cast),
    cvVersions: seedCvVersions(postings, cast),
    pendingCv: new Map(),
    applications,
    approvedToday: 2,
    gmailLinked: true,
    followUps: seedFollowUps(applications),
    telegramBinds: new Map(),
    notifications: seedNotifications(postings),
    channels: seedChannels(cast),
    sources: seedSources(),
    invites: seedInvites(),
    notificationPrefs: seedNotificationPrefs(cast),
    conversations: new Map(seedConversations(postings, cast).map((c) => [c.summary.id, c])),
    seq: 1000,
  };
}

function seedInvites(): Invite[] {
  const day = 86_400_000;
  const at = (offsetDays: number) => new Date(Date.now() + offsetDays * day).toISOString();
  return [
    {
      code: 'K7QM-WX3P-9TRF-2HDN',
      email: 'friend@example.com',
      status: 'PENDING',
      createdAt: at(-1),
      expiresAt: at(6),
    },
    {
      code: 'B4NZ-8YCV-JQ6E-PL2S',
      email: null,
      status: 'USED',
      createdAt: at(-5),
      expiresAt: at(2),
      usedAt: at(-3),
    },
    { code: 'TG5R-MH2K-WX8B-Q3VA', email: null, status: 'EXPIRED', createdAt: at(-20), expiresAt: at(-13) },
  ];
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

/** Postings the user hid; a skipped one stays listed, marked, as the server does it. */
export const isHidden = (postingId: string) => db.feedback.get(postingId) === 'HIDDEN';

export function profileFor(userId: string): Profile {
  let p = db.profiles.get(userId);
  if (!p) {
    p = seedProfile(userId, true, db.cast);
    db.profiles.set(userId, p);
  }
  return p;
}
