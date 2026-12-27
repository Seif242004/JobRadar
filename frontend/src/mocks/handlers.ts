import { http, HttpResponse, type HttpHandler, type PathParams } from 'msw';
import type { Application, ApplicationStatus, ApproveResult, BulkApprove } from '@/api/applications';
import type { FitLevel, MatchBand } from '@/api/common';
import { levelOf } from '@/api/matching';
import type { Bullet, CvHeader, PreferencesInput, Profile, TrackInput } from '@/api/profile';
import type { Channel, ChannelKind, Notification, NotificationPrefs } from '@/api/notifications';
import type { CvRenderRequest, CvRenderSection, CvVersion } from '@/api/tailoring';
import { agentReply } from './agentScript';
import { renderCvPdf } from './cvPdf';
import { mockConfig } from './config';
import {
  DEMO_USER_ID,
  INVITE_CODE,
  db,
  isHidden,
  issueTokens,
  nextId,
  profileFor,
  userIdForRefresh,
} from './db';
import { UNREADABLE_HOSTS } from '@/api/ingestion';
import {
  BASE_CV_BULLETS,
  PDF_DRAFTS,
  PERSON,
  SEED_BULLETS,
  TRACKS,
  seedProfile,
  seedUsage,
  toMatch,
  type MockPosting,
} from './seed';
import { SSE_HEADERS, api, currentUser, latency, page, problem, sleep, sseFrame, unauthorized } from './util';

/**
 * The mock backend: the same paths, bodies and answers as the gateway's public API (/api/**), so
 * `npm run dev:mock` exercises the real client code end to end.
 */

type Json = Record<string, unknown>;
const str = (v: unknown, fallback = ''): string => (typeof v === 'string' ? v : fallback);
const strs = (v: unknown): string[] =>
  Array.isArray(v) ? v.filter((x): x is string => typeof x === 'string') : [];
const readJson = async (request: Request): Promise<Json> => {
  try {
    return (await request.json()) as Json;
  } catch {
    return {};
  }
};

/** Wraps a resolver so it answers 401 without a valid access token and adds latency. */
// eslint-disable-next-line @typescript-eslint/no-unnecessary-type-parameters -- P types the route params per handler
function authed<P extends Record<string, string> = Record<string, string>>(
  resolver: (args: { request: Request; params: P; userId: string }) => Response | Promise<Response>,
) {
  return async ({ request, params }: { request: Request; params: PathParams }) => {
    await latency();
    const userId = currentUser(request);
    if (!userId) return unauthorized();
    return resolver({ request, params: params as P, userId });
  };
}

const now = () => new Date().toISOString();

function allMatches() {
  return db.postings.filter((p) => !isHidden(p.id)).map((p) => toMatch(p, db.feedback));
}

const identity: HttpHandler[] = [
  http.post(api('/auth/login'), async ({ request }) => {
    await latency();
    const body = await readJson(request);
    const email = str(body.email).trim().toLowerCase();
    const password = str(body.password);
    if (!email.includes('@') || password.length < 10) {
      return problem(401, 'bad-credentials', 'Wrong email or password.');
    }
    let user = db.users.get(email);
    if (!user) {
      user = {
        id: nextId('usr'),
        email,
        displayName: email.split('@')[0] ?? null,
        roles: ['USER', 'ADMIN'],
        createdAt: now(),
        lastLoginAt: now(),
      };
      db.users.set(email, user);
      db.profiles.set(user.id, seedProfile(user.id, true));
    }
    user.lastLoginAt = now();
    return HttpResponse.json(issueTokens(user.id));
  }),
  http.post(api('/auth/register'), async ({ request }) => {
    await latency();
    const body = await readJson(request);
    const email = str(body.email).trim().toLowerCase();
    const invite = str(body.inviteCode).trim().toUpperCase();
    // Mirrors open registration: no code is fine, a wrong code is not.
    const oneTime = db.invites.find((i) => i.code === invite && i.status === 'PENDING');
    if (invite && invite !== INVITE_CODE && !oneTime) {
      return problem(
        400,
        'invalid-invite',
        'That invite code is not valid.',
        'Check the code in your invite and try again.',
      );
    }
    if (db.users.has(email)) return problem(409, 'email-taken', 'An account with this email already exists.');
    if (oneTime) {
      oneTime.status = 'USED';
      oneTime.usedAt = now();
    }
    const user = {
      id: nextId('usr'),
      email,
      displayName: str(body.displayName) || null,
      roles: ['USER', 'ADMIN'],
      createdAt: now(),
      lastLoginAt: now(),
    };
    db.users.set(email, user);
    db.profiles.set(user.id, seedProfile(user.id, false));
    return HttpResponse.json(issueTokens(user.id), { status: 201 });
  }),
  http.post(api('/auth/refresh'), async ({ request }) => {
    await latency();
    const body = await readJson(request);
    const token = str(body.refreshToken);
    const userId = userIdForRefresh(token);
    if (!userId) return problem(401, 'invalid-refresh-token', 'Your session ended.');
    db.refreshTokens.delete(token);
    // Someone who comes back gets what the app opens with in the same answer.
    const url = new URL(request.url);
    return HttpResponse.json({
      ...issueTokens(userId),
      ...(url.searchParams.has('parts') && { opening: openingAnswer(url, userId) }),
    });
  }),
  http.post(api('/auth/logout'), async ({ request }) => {
    const body = await readJson(request);
    db.refreshTokens.delete(str(body.refreshToken));
    return new HttpResponse(null, { status: 204 });
  }),
  http.get(
    api('/users/me'),
    authed(({ userId }) => {
      const user = [...db.users.values()].find((u) => u.id === userId);
      if (!user) return problem(404, 'not-found', 'Account not found.');
      return HttpResponse.json(user);
    }),
  ),
  http.patch(
    api('/users/me'),
    authed(async ({ request, userId }) => {
      const body = await readJson(request);
      const user = [...db.users.values()].find((u) => u.id === userId);
      if (!user) return problem(404, 'not-found', 'Account not found.');
      user.displayName = str(body.displayName, user.displayName ?? '');
      return HttpResponse.json(user);
    }),
  ),
  http.post(
    api('/users/me/password'),
    authed(async ({ request, userId }) => {
      const body = await readJson(request);
      // The mock keeps no passwords; like mock sign-in, any current password of 10+ characters passes.
      if (str(body.currentPassword).length < 10) {
        return problem(400, 'wrong-password', 'The current password is incorrect.');
      }
      if (str(body.newPassword).length < 10) {
        return problem(400, 'weak-password', 'The new password must be at least 10 characters.');
      }
      return HttpResponse.json(issueTokens(userId));
    }),
  ),
  http.post(
    api('/users/me/sign-out-others'),
    authed(({ userId }) => HttpResponse.json(issueTokens(userId))),
  ),
  http.delete(
    api('/users/me'),
    authed(({ userId }) => {
      for (const [email, u] of db.users) if (u.id === userId) db.users.delete(email);
      db.profiles.delete(userId);
      return new HttpResponse(null, { status: 204 });
    }),
  ),
];

const isAdmin = (userId: string) =>
  [...db.users.values()].some((u) => u.id === userId && u.roles.includes('ADMIN'));
const forbidden = () => problem(403, 'forbidden', 'Only an admin can manage invites.');
const INVITE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

const invites: HttpHandler[] = [
  http.get(
    api('/invites'),
    authed(({ userId }) => {
      if (!isAdmin(userId)) return forbidden();
      return HttpResponse.json({ items: db.invites, nextCursor: null });
    }),
  ),
  http.post(
    api('/invites'),
    authed(async ({ request, userId }) => {
      if (!isAdmin(userId)) return forbidden();
      const body = await readJson(request);
      const days = typeof body.expiresInDays === 'number' ? body.expiresInDays : 7;
      if (days < 1 || days > 90) return problem(400, 'invalid-invite-ttl', 'An invite lasts 1 to 90 days.');
      const group = () =>
        Array.from(
          { length: 4 },
          () => INVITE_ALPHABET[Math.floor(Math.random() * INVITE_ALPHABET.length)],
        ).join('');
      const email = str(body.email).trim().toLowerCase() || null;
      const invite = {
        code: [group(), group(), group(), group()].join('-'),
        email,
        status: 'PENDING' as const,
        createdAt: now(),
        expiresAt: new Date(Date.now() + days * 86_400_000).toISOString(),
      };
      db.invites.unshift(invite);
      return HttpResponse.json({ code: invite.code, expiresAt: invite.expiresAt, email }, { status: 201 });
    }),
  ),
  http.delete(
    api('/invites/:code'),
    authed<{ code: string }>(({ params, userId }) => {
      if (!isAdmin(userId)) return forbidden();
      const invite = db.invites.find((i) => i.code === params.code);
      if (!invite) return problem(404, 'invite-not-found', 'There is no invite with this code.');
      if (invite.status === 'USED') {
        return problem(
          409,
          'invite-used',
          'Someone already signed up with this invite, so it cannot be revoked.',
        );
      }
      db.invites = db.invites.filter((i) => i !== invite);
      return new HttpResponse(null, { status: 204 });
    }),
  ),
];

/** Invented people, so the admin page of the demo has someone to show. */
const DEMO_PEOPLE = ['Omar Hassan', 'Mariam Adel', 'Youssef Nabil', 'Salma Farouk', 'Karim Mostafa'];

const admin: HttpHandler[] = [
  http.get(
    api('/admin/overview'),
    authed(({ userId }) => {
      if (!isAdmin(userId)) return problem(403, 'forbidden', 'Only an admin can see this.');
      return HttpResponse.json({
        people: db.users.size + DEMO_PEOPLE.length,
        seenThisWeek: db.users.size + 3,
        joinedThisWeek: 2,
        openInvites: db.invites.filter((i) => i.status === 'PENDING').length,
        databaseBytes: 98_000_000,
        databaseLimitBytes: 500_000_000,
        serverStartedAt: new Date(Date.now() - 26 * 3_600_000).toISOString(),
      });
    }),
  ),
  http.get(
    api('/admin/people'),
    authed(({ request, userId }) => {
      if (!isAdmin(userId)) return problem(403, 'forbidden', 'Only an admin can see this.');
      const q = (new URL(request.url).searchParams.get('q') ?? '').toLowerCase();
      const day = (n: number) => new Date(Date.now() - n * 86_400_000).toISOString();
      const items = [
        ...[...db.users.entries()].map(([email, u]) => ({
          id: u.id,
          email,
          displayName: u.displayName,
          admin: u.roles.includes('ADMIN'),
          createdAt: day(40),
          lastSeenAt: now(),
        })),
        ...DEMO_PEOPLE.map((displayName, i) => ({
          id: `person-${String(i)}`,
          email: `${displayName.toLowerCase().replace(' ', '.')}@example.com`,
          displayName,
          admin: false,
          createdAt: day(i * 6 + 1),
          lastSeenAt: i === 4 ? null : day(i * 2),
        })),
      ];
      return HttpResponse.json({
        items: items.filter((p) => (p.displayName ?? '').toLowerCase().includes(q) || p.email.includes(q)),
        total: items.length,
      });
    }),
  ),
];

const P = '/profile/me';
const REQUIRED_BULLETS = 5;

function onboardingStatus(p: Profile) {
  const activeBullets = p.bullets.filter((b) => b.status === 'ACTIVE').length;
  const steps = {
    header: Boolean(p.header.fullName?.trim() && p.header.email?.trim()),
    bullets: activeBullets >= REQUIRED_BULLETS,
    preferences: p.preferences.roles.length > 0,
    trackOrBaseCv: p.tracks.length > 0 || p.baseCvs.length > 0,
  };
  const missing = Object.entries(steps)
    .filter(([, ok]) => !ok)
    .map(([k]) => k);
  return {
    steps,
    activeBullets,
    requiredBullets: REQUIRED_BULLETS,
    missing,
    ready: missing.length === 0,
    completed: Boolean(p.preferences.onboardingCompletedAt),
    completedAt: p.preferences.onboardingCompletedAt ?? null,
  };
}

function bulletFrom(body: Json, base: Partial<Bullet> = {}): Bullet {
  return {
    id: base.id ?? nextId('blt'),
    section: (body.section as Bullet['section'] | undefined) ?? base.section ?? 'OTHER',
    group: (body.group as string | null | undefined) ?? null,
    text: str(body.text, base.text ?? '').trim(),
    tags: strs(body.tags),
    skills: strs(body.skills),
    metrics: strs(body.metrics),
    priority: typeof body.priority === 'number' ? body.priority : (base.priority ?? 3),
    position: base.position ?? 0,
    status: base.status ?? 'ACTIVE',
    source: base.source ?? 'MANUAL',
    updatedAt: now(),
  };
}

const nextPosition = (p: Profile) => p.bullets.reduce((m, b) => Math.max(m, b.position), -1) + 1;
const findBullet = (userId: string, id: string) => profileFor(userId).bullets.find((b) => b.id === id);
const bulletNotFound = () => problem(404, 'not-found', 'Bullet not found.');

const profile: HttpHandler[] = [
  http.get(
    api(P),
    authed(({ userId }) => HttpResponse.json(profileFor(userId))),
  ),
  http.put(
    api(`${P}/preferences`),
    authed(async ({ request, userId }) => {
      const p = profileFor(userId);
      const prefs = (await request.json()) as PreferencesInput;
      // onboardingCompletedAt is the server's: a client cannot set or clear it.
      p.preferences = { ...prefs, onboardingCompletedAt: p.preferences.onboardingCompletedAt ?? null };
      return HttpResponse.json(p.preferences);
    }),
  ),
  http.patch(
    api(`${P}/preferences`),
    authed(async ({ request, userId }) => {
      const p = profileFor(userId);
      p.preferences = { ...p.preferences, ...((await request.json()) as Partial<PreferencesInput>) };
      return HttpResponse.json(p.preferences);
    }),
  ),
  http.get(
    api(`${P}/preferences/from-cv`),
    authed(({ userId }) => {
      // The demo CV is a student's, so the demo suggests student roles once it has any lines.
      const hasCv = profileFor(userId).bullets.some((b) => b.status !== 'ARCHIVED');
      return HttpResponse.json(
        hasCv
          ? {
              roles: ['Java Backend Developer', 'Full-Stack Developer', 'AI Engineer'],
              levels: ['INTERN', 'JUNIOR'],
              jobTypes: ['INTERNSHIP', 'WORKING_STUDENT', 'PART_TIME'],
              stage: 'STUDENT',
              graduationYear: new Date().getFullYear() + 1,
              fields: ['TECH'],
              evidence: {
                'Java Backend Developer': ['java', 'spring boot', 'postgresql'],
                'Full-Stack Developer': ['react', 'typescript', 'node.js'],
                'AI Engineer': ['pytorch', 'machine learning'],
              },
            }
          : { roles: [], levels: [], jobTypes: [], stage: 'UNKNOWN', graduationYear: null, evidence: {} },
      );
    }),
  ),
  http.put(
    api(`${P}/header`),
    authed(async ({ request, userId }) => {
      const header = (await request.json()) as CvHeader;
      profileFor(userId).header = header;
      return HttpResponse.json(header);
    }),
  ),
  http.get(
    api(`${P}/onboarding`),
    authed(({ userId }) => HttpResponse.json(onboardingStatus(profileFor(userId)))),
  ),
  http.post(
    api(`${P}/onboarding/complete`),
    authed(({ userId }) => {
      const p = profileFor(userId);
      const status = onboardingStatus(p);
      if (!status.ready && !status.completed) {
        return problem(
          409,
          'onboarding-incomplete',
          'Onboarding is not finished',
          `Missing: ${status.missing.join(', ')}`,
        );
      }
      p.preferences.onboardingCompletedAt ??= now();
      return HttpResponse.json(onboardingStatus(p));
    }),
  ),
  http.get(
    api(`${P}/bullets`),
    authed(({ request, userId }) => {
      const url = new URL(request.url);
      const status = url.searchParams.get('status');
      const section = url.searchParams.get('section');
      return HttpResponse.json(
        profileFor(userId)
          .bullets.filter((b) => (!status || b.status === status) && (!section || b.section === section))
          .sort((x, y) => x.position - y.position),
      );
    }),
  ),
  http.post(
    api(`${P}/bullets`),
    authed(async ({ request, userId }) => {
      const body = await readJson(request);
      if (!str(body.text).trim()) return problem(400, 'validation', 'Write the bullet text.');
      const p = profileFor(userId);
      const bullet = bulletFrom(body, { position: nextPosition(p) });
      p.bullets.push(bullet);
      return HttpResponse.json(bullet, { status: 201 });
    }),
  ),
  http.post(
    api(`${P}/bullets/batch`),
    authed(async ({ request, userId }) => {
      const { bullets } = (await readJson(request)) as { bullets?: Record<string, unknown>[] };
      const p = profileFor(userId);
      const added = (bullets ?? [])
        .filter((b) => !p.bullets.some((x) => x.text === b.text && x.section === b.section))
        .map((b) => {
          const bullet = bulletFrom(b, { position: nextPosition(p) });
          p.bullets.push(bullet);
          return bullet;
        });
      return HttpResponse.json(added, { status: 201 });
    }),
  ),
  http.put(
    api(`${P}/bullets/order`),
    authed(async ({ request, userId }) => {
      const ids = strs((await readJson(request)).ids);
      const p = profileFor(userId);
      ids.forEach((id, i) => {
        const b = p.bullets.find((x) => x.id === id);
        if (b) b.position = i;
      });
      // The server lists bullets in this order, so the demo's profile must too.
      p.bullets.sort((x, y) => x.section.localeCompare(y.section) || x.position - y.position);
      return HttpResponse.json(
        p.bullets.filter((b) => ids.includes(b.id)).sort((x, y) => x.position - y.position),
      );
    }),
  ),
  http.post(
    api(`${P}/bullets/confirm`),
    authed(async ({ request, userId }) => {
      const ids = strs((await readJson(request)).ids);
      const confirmed = profileFor(userId).bullets.filter((b) => ids.includes(b.id) && b.status === 'DRAFT');
      for (const b of confirmed) {
        b.status = 'ACTIVE';
        b.updatedAt = now();
      }
      return HttpResponse.json(confirmed);
    }),
  ),
  http.delete(
    api(`${P}/bullets/drafts`),
    authed(({ request, userId }) => {
      const ids = new URL(request.url).searchParams.getAll('ids');
      const p = profileFor(userId);
      const before = p.bullets.length;
      p.bullets = p.bullets.filter(
        (b) => !(b.status === 'DRAFT' && (ids.length === 0 || ids.includes(b.id))),
      );
      return HttpResponse.json({ discarded: before - p.bullets.length });
    }),
  ),
  http.put(
    api(`${P}/bullets/:id`),
    authed<{ id: string }>(async ({ request, params, userId }) => {
      const current = findBullet(userId, params.id);
      if (!current) return bulletNotFound();
      Object.assign(current, bulletFrom(await readJson(request), current));
      return HttpResponse.json(current);
    }),
  ),
  http.delete(
    api(`${P}/bullets/:id`),
    authed<{ id: string }>(({ params, userId }) => {
      const p = profileFor(userId);
      if (!p.bullets.some((b) => b.id === params.id)) return bulletNotFound();
      p.bullets = p.bullets.filter((b) => b.id !== params.id);
      for (const cv of p.baseCvs) cv.bulletIds = cv.bulletIds.filter((id) => id !== params.id);
      return new HttpResponse(null, { status: 204 });
    }),
  ),
  http.post(
    api(`${P}/bullets/:id/archive`),
    authed<{ id: string }>(({ params, userId }) => {
      const b = findBullet(userId, params.id);
      if (!b) return bulletNotFound();
      b.status = 'ARCHIVED';
      return HttpResponse.json(b);
    }),
  ),
  http.post(
    api(`${P}/bullets/:id/restore`),
    authed<{ id: string }>(({ params, userId }) => {
      const b = findBullet(userId, params.id);
      if (!b) return bulletNotFound();
      b.status = 'ACTIVE';
      return HttpResponse.json(b);
    }),
  ),
  http.post(
    api(`${P}/import/cv-pdf`),
    authed(async ({ request, userId }) => {
      const form = await request.formData();
      const file = form.get('file');
      if (!(file instanceof File) || !file.name.toLowerCase().endsWith('.pdf')) {
        return problem(415, 'unsupported-file', 'Upload a PDF file.');
      }
      await sleep(mockConfig.latencyMs * 4, request.signal).catch(() => undefined);
      const p = profileFor(userId);
      const existing = new Set(p.bullets.map((b) => b.text.toLowerCase()));
      const fresh = PDF_DRAFTS.filter((d) => !existing.has(d.text.toLowerCase()));
      let position = nextPosition(p);
      const drafts: Bullet[] = fresh.map((d) => ({
        ...d,
        id: nextId('blt'),
        position: position++,
        updatedAt: now(),
      }));
      p.bullets.push(...drafts);
      const detectedHeader = {
        fullName: PERSON.name,
        email: PERSON.email,
        location: 'Cairo, Egypt',
        headline: 'Computer Engineering student',
        links: [],
        education: [],
        languages: [],
        groups: [],
      };
      const headerUpdated = !p.header.fullName;
      if (headerUpdated) p.header = { ...p.header, ...detectedHeader };
      return HttpResponse.json({
        drafts,
        duplicatesSkipped: PDF_DRAFTS.length - fresh.length,
        detectedHeader,
        headerUpdated,
        truncated: false,
        preferencesFilled: [],
      });
    }),
  ),
  http.post(
    api(`${P}/import`),
    authed(async ({ request, userId }) => {
      const body = await readJson(request);
      if (!body.header && !body.bullets && !body.profile) {
        return problem(400, 'invalid-import', 'This file is not a JobRadar v1 export.');
      }
      const p = profileFor(userId);
      const existing = new Set(p.bullets.map((b) => b.text));
      const added = SEED_BULLETS.filter((b) => !existing.has(b.text));
      let position = nextPosition(p);
      p.bullets.push(...added.map((b) => ({ ...b, id: nextId('blt'), position: position++ })));
      const headerUpdated = !p.header.fullName;
      if (headerUpdated) p.header = { ...seedProfile(userId, true).header };
      return HttpResponse.json({
        applied: true,
        bulletsCreated: added.length,
        draftsCreated: 0,
        bulletsSkipped: SEED_BULLETS.length - added.length,
        headerUpdated,
        preferencesUpdated: false,
      });
    }),
  ),
  http.get(
    api(`${P}/suggestions`),
    authed(({ request, userId }) => {
      const status = new URL(request.url).searchParams.get('status');
      // A suggestion rewrites a bullet the user has. Once that bullet is gone or
      // edited (an uploaded CV replaces the demo bullets), it no longer applies.
      const texts = new Map(profileFor(userId).bullets.map((b) => [b.id, b.text]));
      const grounded = (x: (typeof db.suggestions)[number]) =>
        !x.bulletId || texts.get(x.bulletId) === x.originalText;
      return HttpResponse.json(db.suggestions.filter((x) => (!status || x.status === status) && grounded(x)));
    }),
  ),
  http.post(
    api(`${P}/suggestions/:id/accept`),
    authed<{ id: string }>(async ({ request, params, userId }) => {
      const body = await readJson(request);
      const s = db.suggestions.find((x) => x.id === params.id);
      if (!s) return problem(404, 'not-found', 'Suggestion not found.');
      if (s.status !== 'PENDING')
        return problem(409, 'suggestion-decided', 'This suggestion was already decided.');
      if (s.flags.length && body.acknowledgeFlags !== true) {
        return problem(409, 'flags-not-acknowledged', 'Suggestion has warnings', s.flagDetails.join('; '));
      }
      const p = profileFor(userId);
      let bullet = s.bulletId ? p.bullets.find((b) => b.id === s.bulletId) : undefined;
      if (bullet) {
        bullet.text = s.proposedText;
        bullet.updatedAt = now();
      } else {
        bullet = bulletFrom(
          { section: s.section ?? 'PROJECT', group: s.group ?? null, text: s.proposedText },
          { position: nextPosition(p), source: 'AGENT' },
        );
        p.bullets.push(bullet);
      }
      s.status = 'ACCEPTED';
      s.decidedAt = now();
      return HttpResponse.json({ suggestion: s, bullet });
    }),
  ),
  http.post(
    api(`${P}/suggestions/:id/reject`),
    authed<{ id: string }>(({ params }) => {
      const s = db.suggestions.find((x) => x.id === params.id);
      if (!s) return problem(404, 'not-found', 'Suggestion not found.');
      s.status = 'REJECTED';
      s.decidedAt = now();
      return HttpResponse.json(s);
    }),
  ),
  http.post(
    api(`${P}/base-cvs`),
    authed(async ({ request, userId }) => {
      const body = await readJson(request);
      const cv = {
        id: nextId('bcv'),
        name: str(body.name, 'Base CV'),
        trackId: null,
        bulletIds: strs(body.bulletIds),
      };
      profileFor(userId).baseCvs.push(cv);
      return HttpResponse.json(cv, { status: 201 });
    }),
  ),
  http.put(
    api(`${P}/base-cvs/:id/bullets`),
    authed<{ id: string }>(async ({ request, params, userId }) => {
      const cv = profileFor(userId).baseCvs.find((c) => c.id === params.id);
      if (!cv) return problem(404, 'not-found', 'Base CV not found.');
      cv.bulletIds = strs((await readJson(request)).bulletIds);
      return HttpResponse.json(cv);
    }),
  ),
  http.put(
    api(`${P}/base-cvs/:id`),
    authed<{ id: string }>(async ({ request, params, userId }) => {
      const cv = profileFor(userId).baseCvs.find((c) => c.id === params.id);
      if (!cv) return problem(404, 'not-found', 'Base CV not found.');
      cv.name = str((await readJson(request)).name, cv.name);
      return HttpResponse.json(cv);
    }),
  ),
  http.delete(
    api(`${P}/base-cvs/:id`),
    authed<{ id: string }>(({ params, userId }) => {
      const p = profileFor(userId);
      p.baseCvs = p.baseCvs.filter((c) => c.id !== params.id);
      for (const t of p.tracks) if (t.baseCvId === params.id) t.baseCvId = null;
      return new HttpResponse(null, { status: 204 });
    }),
  ),
  http.post(
    api(`${P}/tracks`),
    authed(async ({ request, userId }) => {
      const body = (await request.json()) as TrackInput;
      const track = { ...body, active: body.active, id: nextId('trk') };
      profileFor(userId).tracks.push(track);
      return HttpResponse.json(track, { status: 201 });
    }),
  ),
  http.put(
    api(`${P}/tracks/:id`),
    authed<{ id: string }>(async ({ request, params, userId }) => {
      const body = (await request.json()) as TrackInput;
      const p = profileFor(userId);
      const track = p.tracks.find((t) => t.id === params.id);
      if (!track) return problem(404, 'not-found', 'Track not found.');
      Object.assign(track, body);
      return HttpResponse.json(track);
    }),
  ),
  http.delete(
    api(`${P}/tracks/:id`),
    authed<{ id: string }>(({ params, userId }) => {
      const p = profileFor(userId);
      p.tracks = p.tracks.filter((t) => t.id !== params.id);
      return new HttpResponse(null, { status: 204 });
    }),
  ),
];

const SUMMARY_KEYS = [
  'postingId',
  'title',
  'companyName',
  'location',
  'remotePolicy',
  'band',
  'fitLevel',
  'priority',
  'fitScore',
  'reason',
  'ageMinutes',
  'deadline',
  'trackId',
  'feedback',
  'kind',
  'seniority',
  'field',
  'forStudents',
  'salary',
  'country',
] as const;

type MockMatch = ReturnType<typeof allMatches>[number];

/** Everything a search looks through. */
const textOf = (m: MockMatch) => {
  const p = db.postings.find((x) => x.id === m.postingId);
  return `${m.title} ${m.companyName ?? ''} ${m.location ?? ''} ${p?.description ?? ''}`.toLowerCase();
};

/** The same filters GET /matches applies on the server, read from the query string. */
function matchesFilter(url: URL): (m: MockMatch) => boolean {
  const sp = url.searchParams;
  const list = (k: string) =>
    (sp.get(k) ?? '')
      .split(',')
      .map((v) => v.trim())
      .filter(Boolean);
  const band = sp.get('band');
  const fit = sp.get('fit');
  const trackId = sp.get('trackId');
  const q = (sp.get('q') ?? '').trim().toLowerCase();
  const company = (sp.get('company') ?? '').trim().toLowerCase();
  const countries = list('country').map((c) => c.toLowerCase());
  const remote = list('remote');
  const anywhere = sp.get('remoteAnywhere') === 'true';
  const kinds = list('kind');
  const levels = list('seniority');
  const fields = list('field');
  const days = Number(sp.get('postedWithinDays') ?? 0);
  const students = sp.get('students') === 'true';
  const salary = sp.get('salary') === 'true';
  const saved = sp.get('saved') === 'true';
  return (m) =>
    (!band || m.band === band) &&
    (!fit || levelOf(m) === fit) &&
    (!trackId || m.trackId === trackId) &&
    q.split(/\s+/).every((word) => textOf(m).includes(word)) &&
    (!company || (m.companyName ?? '').toLowerCase().includes(company)) &&
    (!countries.length ||
      countries.includes((m.country ?? '').toLowerCase()) ||
      (anywhere && m.remotePolicy === 'REMOTE')) &&
    (!remote.length || remote.includes(m.remotePolicy ?? 'UNKNOWN')) &&
    (!kinds.length || kinds.includes(m.kind ?? '')) &&
    (!levels.length || levels.includes(m.seniority ?? '')) &&
    (!fields.length || fields.includes(m.field ?? '')) &&
    (!days || m.ageMinutes <= days * 24 * 60) &&
    (!students || m.forStudents) &&
    (!salary || Boolean(m.salary)) &&
    (!saved || m.feedback === 'SAVED');
}

function countBy(matches: MockMatch[], key: (m: MockMatch) => string | null | undefined) {
  const out: Record<string, number> = {};
  for (const m of matches) {
    const k = key(m);
    if (k) out[k] = (out[k] ?? 0) + 1;
  }
  return out;
}

function matchStats() {
  const perBand: Partial<Record<MatchBand, number>> = {};
  const perFit: Partial<Record<FitLevel, number>> = {};
  let newHotToday = 0;
  const matches = allMatches();
  for (const m of matches) {
    perBand[m.band] = (perBand[m.band] ?? 0) + 1;
    const level = levelOf(m);
    perFit[level] = (perFit[level] ?? 0) + 1;
    if (m.band === 'HOT' && m.ageMinutes < 24 * 60) newHotToday += 1;
  }
  const marked = (kind: string) => db.postings.filter((p) => db.feedback.get(p.id) === kind).length;
  return {
    perBand,
    perFit,
    newHotToday,
    total: matches.length,
    saved: marked('SAVED'),
    hidden: marked('HIDDEN'),
  };
}

function matchList(url: URL) {
  const all =
    url.searchParams.get('hidden') === 'true'
      ? db.postings.filter((p) => db.feedback.get(p.id) === 'HIDDEN').map((p) => toMatch(p, db.feedback))
      : allMatches();
  const sort = url.searchParams.get('sort');
  const closes = (m: MockMatch) => (m.deadline ? Date.parse(m.deadline) : 0);
  const items = all
    .filter(matchesFilter(url))
    .filter((m) => sort !== 'CLOSING' || closes(m) >= Date.now())
    .sort((a, b) =>
      sort === 'NEWEST'
        ? a.ageMinutes - b.ageMinutes
        : sort === 'CLOSING'
          ? closes(a) - closes(b)
          : b.priority - a.priority,
    )
    .map((m) => Object.fromEntries(SUMMARY_KEYS.map((k) => [k, m[k]])));
  return page(items, url);
}

const notificationList = (url: URL) => ({
  ...page(db.notifications, url, 30),
  unreadCount: db.notifications.filter((x) => !x.readAt).length,
});

/** Without `days` the server uses the limit in the person's profile and says which it was. */
function openingAnswer(url: URL, userId: string) {
  const parts = (url.searchParams.get('parts') ?? '').split(',');
  const days = Number(url.searchParams.get('days') ?? profileFor(userId).preferences.maxPostingAgeDays);
  const matches = matchList(new URL(`/matches?limit=100&postedWithinDays=${days}`, url));
  const tag = `t${JSON.stringify([matches.items.length, [...db.feedback]]).length}`;
  return {
    ...(parts.includes('me') && { me: [...db.users.values()].find((u) => u.id === userId) }),
    ...(parts.includes('profile') && { profile: profileFor(userId) }),
    ...(parts.includes('sources') && { sources: { items: db.sources } }),
    ...(parts.includes('notifications') && { notifications: notificationList(new URL('/', url)) }),
    ...(parts.includes('matches') && { matchesTag: tag, matchesDays: days }),
    ...(parts.includes('matches') &&
      url.searchParams.get('seen') !== tag && { matches, stats: matchStats() }),
  };
}

const matching: HttpHandler[] = [
  // Everything the radar opens with, in one answer (services/lite Opening.java).
  http.get(
    api('/opening'),
    authed(({ request, userId }) => HttpResponse.json(openingAnswer(new URL(request.url), userId))),
  ),
  http.get(
    api('/matches/stats'),
    authed(() => HttpResponse.json(matchStats())),
  ),
  http.get(
    api('/matches'),
    authed(({ request }) => HttpResponse.json(matchList(new URL(request.url)))),
  ),
  http.get(
    api('/matches/facets'),
    authed(() => {
      const matches = allMatches();
      return HttpResponse.json({
        countries: countBy(matches, (m) => m.country),
        kinds: countBy(matches, (m) => m.kind),
        seniorities: countBy(matches, (m) => m.seniority),
        fields: countBy(matches, (m) => m.field),
        remote: countBy(matches, (m) => m.remotePolicy ?? 'UNKNOWN'),
        companies: countBy(matches, (m) => m.companyName),
        forStudents: matches.filter((m) => m.forStudents).length,
        withSalary: matches.filter((m) => m.salary).length,
        total: matches.length,
      });
    }),
  ),
  http.get(
    api('/matches/:id'),
    authed<{ id: string }>(({ params }) => {
      const p = db.postings.find((x) => x.id === params.id);
      return p
        ? HttpResponse.json(toMatch(p, db.feedback))
        : problem(404, 'not-found', 'This posting is no longer in your matches.');
    }),
  ),
  http.post(
    api('/matches/:id/feedback'),
    authed<{ id: string }>(async ({ request, params }) => {
      const kind = str((await readJson(request)).kind);
      if (!['APPLIED', 'SKIPPED', 'SAVED', 'HIDDEN'].includes(kind)) {
        return problem(400, 'validation', 'Unknown feedback kind.');
      }
      db.feedback.set(params.id, kind);
      return HttpResponse.json(
        { id: nextId('fbk'), postingId: params.id, kind, createdAt: now() },
        { status: 201 },
      );
    }),
  ),
  http.delete(
    api('/matches/:id/feedback'),
    authed<{ id: string }>(({ params }) => {
      if (!db.postings.some((x) => x.id === params.id))
        return problem(404, 'not-found', 'This posting is no longer in your matches.');
      db.feedback.delete(params.id);
      return new HttpResponse(null, { status: 204 });
    }),
  ),
  http.get(
    api('/search/semantic'),
    authed(({ request }) => {
      const url = new URL(request.url);
      const words = (url.searchParams.get('q') ?? '').toLowerCase().split(/\s+/).filter(Boolean);
      const limit = Number(url.searchParams.get('limit') ?? 10);
      const items = db.postings
        .map((p) => {
          const hay = `${p.title} ${p.description ?? ''}`.toLowerCase();
          const hits = words.filter((w) => hay.includes(w)).length;
          return { p, similarity: words.length ? 0.4 + (0.55 * hits) / words.length : 0.5 };
        })
        .sort((a, b) => b.similarity - a.similarity)
        .slice(0, limit)
        .map(({ p, similarity }) => ({
          postingId: p.id,
          title: p.title,
          companyName: p.companyName,
          similarity: Number(similarity.toFixed(3)),
        }));
      return HttpResponse.json({ items });
    }),
  ),
  // Registered before /postings/:id so "manual" is never read as an id.
  http.post(
    api('/postings/manual'),
    authed(async ({ request }) => {
      const body = await readJson(request);
      const url = str(body.url).trim();
      const text = str(body.text).trim();
      if (!url && !text) return problem(400, 'invalid-request', 'Send either a link or the job text.');
      const host = url ? new URL(url).hostname : '';
      if (url && UNREADABLE_HOSTS.some((h) => host === h || host.endsWith(`.${h}`))) {
        return problem(
          422,
          'host-not-fetched',
          'Link not readable',
          `${host} forbids automated reading; paste the text instead.`,
        );
      }
      const known = url ? db.postings.find((p) => p.sourceUrl === url || p.applyUrl === url) : undefined;
      if (known) {
        const { track: _t, fit: _f, ageMinutes: _a, reason: _r, ...posting } = known;
        return HttpResponse.json(posting, { status: 200 });
      }
      const firstLine =
        text
          .split('\n')
          .find((l) => l.trim())
          ?.trim() ?? '';
      const title =
        str(body.title).trim() ||
        firstLine.slice(0, 120) ||
        decodeURIComponent(new URL(url).pathname.split('/').filter(Boolean).pop() ?? 'Job').replace(
          /[-_]+/g,
          ' ',
        );
      const at = now();
      const created: MockPosting = {
        id: nextId('post'),
        source: 'manual',
        externalId: null,
        companyName: str(body.companyName).trim() || (url ? host.replace(/^www\./, '') : null),
        title,
        location: null,
        remotePolicy: null,
        level: null,
        jobType: null,
        description: text || null,
        applyUrl: str(body.applyUrl).trim() || url || null,
        applyChannel: 'WEB',
        applyEmail: null,
        sourceUrl: url || null,
        postedAt: null,
        firstSeenAt: at,
        lastSeenAt: at,
        closedAt: null,
        deadline: null,
        trust: { score: 1, flags: [], lowTrust: false },
        contactEmails: [],
        track: 0,
        fit: 70,
        ageMinutes: 0,
        reason: 'You added this one yourself.',
      };
      db.postings.unshift(created);
      const { track: _t, fit: _f, ageMinutes: _a, reason: _r, ...posting } = created;
      return HttpResponse.json(posting, { status: 201 });
    }),
  ),
  http.get(
    api('/postings/:id'),
    authed<{ id: string }>(({ params }) => {
      const p = db.postings.find((x) => x.id === params.id);
      if (!p) return problem(404, 'not-found', 'Posting not found.');
      const { track: _t, fit: _f, ageMinutes: _a, reason: _r, ...posting } = p;
      const inText = (p.description ?? '').match(/[\w.+-]+@[\w-]+(?:\.[\w-]+)+/g) ?? [];
      const contactEmails = [...new Set([p.applyEmail, ...inText].filter((e): e is string => Boolean(e)))];
      return HttpResponse.json({ ...posting, contactEmails });
    }),
  ),
];

const PDF_HEADERS = { 'Content-Type': 'application/pdf' };

/** Track keywords as a CV would write them. */
const SKILL_NAMES: Record<string, string> = {
  java: 'Java',
  spring: 'Spring Boot',
  postgresql: 'PostgreSQL',
  kafka: 'Kafka',
  python: 'Python',
  pytorch: 'PyTorch',
  llm: 'LLMs',
  nlp: 'NLP',
  react: 'React',
  typescript: 'TypeScript',
  node: 'Node.js',
};

/** What the summary says the person brings, by track. */
const TRACK_FOCUS = [
  'Builds Java and Spring Boot services with Kafka and PostgreSQL, and cares about fast, well-tested APIs.',
  'Works in Python and PyTorch, with shipped projects in Arabic document reading and retrieval with LLMs.',
  'Builds React and TypeScript front ends on Spring Boot or Node.js back ends, from database to screen.',
];

/**
 * The sample person's tailored CV as the server would lay it out. Like the real tailoring, it never
 * rewrites a line: it keeps the version's bullets, puts the ones closest to the job first in each
 * entry, moves the matching skills to the front and points the summary at the job.
 */
function tailoredCvRequest(v: CvVersion, userId: string): CvRenderRequest {
  const prof = profileFor(userId);
  const h = prof.header;
  const posting = db.postings.find((p) => p.id === v.postingId);
  const track = posting ? posting.track % 3 : 0;
  const keywords: readonly string[] = TRACKS[track]?.keywords ?? [];
  const skillNames = keywords.map((k) => (SKILL_NAMES[k] ?? k).toLowerCase());
  const relevance = (b: Bullet) => b.tags.filter((t) => keywords.includes(t)).length * 10 + b.priority;
  const chosen = v.bulletIds
    .map((id) => prof.bullets.find((b) => b.id === id))
    .filter((b): b is Bullet => Boolean(b));
  const groupOrder = (name: string) => {
    const i = h.groups.findIndex((g) => g.name === name);
    return i < 0 ? h.groups.length : i;
  };
  const entriesOf = (section: Bullet['section']) => {
    const groups = new Map<string, Bullet[]>();
    for (const b of chosen.filter((x) => x.section === section)) {
      const key = b.group ?? '';
      groups.set(key, [...(groups.get(key) ?? []), b]);
    }
    return [...groups]
      .sort(([a], [b]) => groupOrder(a) - groupOrder(b))
      .map(([title, bullets]) => {
        const meta = h.groups.find((g) => g.name === title);
        return {
          title,
          bullets: [...bullets].sort((a, b) => relevance(b) - relevance(a)).map((b) => b.text),
          dates: meta?.dates ?? undefined,
          subtitle: meta?.subtitle ?? undefined,
        };
      });
  };
  const sections: CvRenderSection[] = [];
  const intro = PERSON.summary;
  const target = v.postingTitle
    ? ` Looking for a ${v.postingTitle.split(',')[0] ?? v.postingTitle} role${v.companyName ? ` at ${v.companyName}` : ''}.`
    : '';
  sections.push({
    kind: 'lines',
    title: 'Professional Summary',
    lines: [`${intro} ${TRACK_FOCUS[track] ?? ''}${target}`.trim()],
  });
  const education = h.education.map((e) => ({
    title: [e.degree, e.school].filter(Boolean).join(' · '),
    dates: [e.start, e.end].filter(Boolean).join(' – ') || undefined,
    bullets: chosen.filter((b) => b.section === 'EDUCATION').map((b) => b.text),
  }));
  if (education.length) sections.push({ kind: 'entries', title: 'Education', entries: education });
  const experience = entriesOf('EXPERIENCE');
  if (experience.length) sections.push({ kind: 'entries', title: 'Experience', entries: experience });
  const projects = entriesOf('PROJECT');
  if (projects.length) sections.push({ kind: 'entries', title: 'Projects', entries: projects });
  // Skill rows are "Category: items"; rows and items that match the job move to the front.
  const hits = (item: string) => (skillNames.includes(item.trim().toLowerCase()) ? 1 : 0);
  const rows = chosen
    .filter((b) => b.section === 'SKILL')
    .map((b) => {
      const at = b.text.indexOf(': ');
      if (at < 0) return { text: b.text, score: 0 };
      const items = b.text.slice(at + 2).split(', ');
      const sorted = [...items].sort((a, c) => hits(c) - hits(a));
      return {
        text: `${b.text.slice(0, at)}: ${sorted.join(', ')}`,
        score: items.reduce((s, i) => s + hits(i), 0),
      };
    })
    .sort((a, b) => b.score - a.score)
    .map((r) => r.text);
  if (rows.length) sections.push({ kind: 'skills', title: 'Technical Skills', rows });
  const other = entriesOf('OTHER');
  if (other.length) sections.push({ kind: 'entries', title: 'Leadership and Awards', entries: other });
  if (h.languages.length)
    sections.push({ kind: 'lines', title: 'Languages', lines: [h.languages.join('\t')] });
  return {
    name: h.fullName ?? PERSON.name,
    contacts: [
      ...[h.location, h.phone, h.email].filter((c): c is string => Boolean(c)).map((text) => ({ text })),
      ...h.links.map((l) => ({ text: l.url.replace(/^https?:\/\//, ''), url: l.url })),
    ],
    sections,
  };
}

/** Turns a PENDING version READY once its time has come (the tailoring worker finishing). */
function settle(v: CvVersion): CvVersion {
  const readyAt = db.pendingCv.get(v.id);
  if (v.status === 'PENDING' && readyAt !== undefined && Date.now() >= readyAt) {
    v.status = 'READY';
    v.pdfUrl = `/api/cv/${v.id}/pdf`;
    v.pageCount = 1;
    v.updatedAt = now();
    db.pendingCv.delete(v.id);
  }
  return v;
}

const tailorKeys = new Map<string, string>();

/** The track's one-page CV bullets the user still has, or all of them when none are left. */
function baseBullets(active: Bullet[], track: number): string[] {
  const ids = new Set(active.map((b) => b.id));
  const base = (BASE_CV_BULLETS[track % 3] ?? []).filter((id) => ids.has(id));
  return base.length > 0 ? base : active.map((b) => b.id);
}

const tailoring: HttpHandler[] = [
  http.post(
    api('/cv'),
    authed(async ({ request, userId }) => {
      const key = request.headers.get('Idempotency-Key');
      const replay = key ? db.cvVersions.find((v) => v.id === tailorKeys.get(key)) : undefined;
      if (replay) return HttpResponse.json(settle(replay), { status: 200 });
      const body = await readJson(request);
      const postingId = str(body.postingId);
      const p = db.postings.find((x) => x.id === postingId);
      if (!p) return problem(404, 'not-found', 'Posting not found.');
      const prof = profileFor(userId);
      const active = prof.bullets.filter((b) => b.status === 'ACTIVE');
      if (active.length === 0)
        return problem(409, 'no-bullets', 'Add bullets to your profile before tailoring.');
      const track = TRACKS[p.track];
      const id = nextId('cv');
      // With latency the service answers 202 and finishes in the background; tests get 201 READY.
      const pending = mockConfig.latencyMs > 0;
      const version: CvVersion = {
        id,
        postingId,
        baseCvId: str(body.baseCvId) || (prof.tracks[p.track]?.baseCvId ?? null),
        bulletIds: baseBullets(active, p.track),
        headline: null,
        atsScore: Math.min(96, p.fit + 6),
        matchedKeywords: [...(track?.keywords ?? [])].slice(0, 3),
        missingKeywords: p.track === 0 ? ['kubernetes'] : p.track === 1 ? ['mlops'] : ['graphql'],
        pdfUrl: pending ? null : `/api/cv/${id}/pdf`,
        pageCount: pending ? null : 1,
        status: pending ? 'PENDING' : 'READY',
        error: null,
        selectionMethod: 'EMBEDDING',
        trigger: 'USER',
        postingTitle: p.title,
        companyName: p.companyName,
        createdAt: now(),
        updatedAt: now(),
      };
      db.cvVersions.unshift(version);
      if (pending) db.pendingCv.set(id, Date.now() + mockConfig.latencyMs * 12);
      if (key) tailorKeys.set(key, id);
      return HttpResponse.json(version, { status: pending ? 202 : 201 });
    }),
  ),
  http.get(
    api('/cv'),
    authed(({ request }) => {
      const url = new URL(request.url);
      const postingId = url.searchParams.get('postingId');
      const items = db.cvVersions.filter((v) => !postingId || v.postingId === postingId).map(settle);
      return HttpResponse.json(page(items, url, 50));
    }),
  ),
  http.get(
    api('/cv/:id/pdf'),
    authed<{ id: string }>(({ params, userId }) => {
      const v = db.cvVersions.find((x) => x.id === params.id);
      if (!v) return problem(404, 'not-found', 'CV version not found.');
      if (settle(v).status !== 'READY') return problem(409, 'cv-not-ready', 'This CV is still being made.');
      return new HttpResponse(renderCvPdf(tailoredCvRequest(v, userId)), { headers: PDF_HEADERS });
    }),
  ),
  http.get(
    api('/cv/:id'),
    authed<{ id: string }>(({ params }) => {
      const v = db.cvVersions.find((x) => x.id === params.id);
      return v ? HttpResponse.json(settle(v)) : problem(404, 'not-found', 'CV version not found.');
    }),
  ),
  // Draws the CV sent to it, as the server does, in the browser.
  http.post(
    api('/cv-render'),
    authed(async ({ request }) => {
      const raw: Partial<CvRenderRequest> = await readJson(request);
      if (typeof raw.name !== 'string' || !Array.isArray(raw.sections))
        return problem(400, 'invalid-cv', 'This is not a CV to draw.');
      const body = { ...raw, contacts: Array.isArray(raw.contacts) ? raw.contacts : [] } as CvRenderRequest;
      return new HttpResponse(renderCvPdf(body), {
        headers: PDF_HEADERS,
      });
    }),
  ),
  // The demo has no AI model, so the tailor dialog shows that and keeps its own rules.
  http.post(
    api('/cv-plan'),
    authed(() => problem(503, 'no-ai', 'No AI model is set up, so the CV is fitted by the built-in rules.')),
  ),
  // Nor for cold e-mails: the dialog writes its own draft from the template.
  http.post(
    api('/cold-email'),
    authed(() =>
      problem(503, 'no-ai', 'No AI model is set up, so the draft comes from the built-in template.'),
    ),
  ),
  http.get(
    api('/ats/:postingId'),
    authed<{ postingId: string }>(({ params, userId }) => {
      const p = db.postings.find((x) => x.id === params.postingId);
      const fit = p?.fit ?? 60;
      const results = profileFor(userId).baseCvs.map((cv, i) => ({
        baseCvId: cv.id,
        name: cv.name,
        score: Math.max(30, Math.min(95, fit - i * 9 + (p?.track === i ? 12 : 0))),
        matchedKeywords: ['java', 'spring boot', 'postgresql', 'docker'].slice(0, 4 - i),
        missingKeywords: ['kubernetes', 'grpc', 'redis'].slice(0, 1 + i),
      }));
      results.sort((a, b) => b.score - a.score);
      return HttpResponse.json({ postingId: params.postingId, results });
    }),
  ),
];

const PROBLEMS = 'https://jobradar.dev/problems/';

function capResetsAt() {
  const reset = new Date();
  reset.setHours(24, 0, 0, 0);
  return reset.toISOString();
}

const dailyCap = (userId: string) => profileFor(userId).preferences.dailyApplicationCap;

/**
 * One approval, as application-service decides it: an email application is sent from Gmail now
 * (within the daily cap); any other channel is approved for the user to apply on the site.
 */
function approveOne(id: string, userId: string): ApproveResult {
  const app = db.applications.find((a) => a.id === id);
  if (!app) return { id, outcome: 'NOT_FOUND', status: null, detail: 'Application not found.' };
  const retry = app.status === 'APPROVED' && app.sendState === 'FAILED';
  if (app.status !== 'PROPOSED' && !retry) {
    return app.status === 'APPROVED' || app.status === 'SENT'
      ? { id, outcome: 'UNCHANGED', status: app.status, application: app }
      : {
          id,
          outcome: 'NOT_APPROVABLE',
          status: app.status,
          detail: 'It is no longer waiting for approval.',
        };
  }
  const blocked = (code: string, detail: string): ApproveResult => ({
    id,
    outcome: 'BLOCKED',
    status: app.status,
    type: PROBLEMS + code,
    detail,
    application: app,
  });
  if (app.channel === 'EMAIL') {
    if (!db.gmailLinked)
      return blocked('gmail-not-linked', 'Connect Gmail in Settings to send email applications.');
    if (!app.cvVersionId) return blocked('cv-required', 'Tailor a CV first; it goes out as the attachment.');
    if (db.approvedToday >= dailyCap(userId)) {
      return {
        id,
        outcome: 'CAP_REACHED',
        status: app.status,
        type: `${PROBLEMS}daily-cap-reached`,
        detail: 'Today’s email cap is reached.',
        application: app,
      };
    }
    db.approvedToday += 1;
    app.status = 'SENT';
    app.sendState = 'SENT';
    app.lastSendError = null;
    app.approvedAt ??= now();
    app.sentAt = now();
    app.updatedAt = now();
    db.followUps.push({
      id: nextId('fup'),
      applicationId: app.id,
      postingId: app.postingId,
      postingTitle: app.postingTitle,
      companyName: app.companyName,
      status: 'SENT',
      sentAt: app.sentAt,
      dueAt: new Date(Date.now() + 7 * 24 * 3_600_000).toISOString(),
      daysSinceSent: 0,
      ghostSuggested: false,
      suggestedStatus: null,
    });
    return { id, outcome: 'SENT', status: 'SENT', application: app };
  }
  app.status = 'APPROVED';
  app.approvedAt = now();
  app.updatedAt = now();
  return { id, outcome: 'APPROVED', status: 'APPROVED', application: app };
}

/** The tracker's moves (application-service's state machine). */
const TRANSITIONS: Partial<Record<ApplicationStatus, ApplicationStatus[]>> = {
  PROPOSED: ['APPLIED_MANUALLY', 'WITHDRAWN'],
  APPROVED: ['SENT', 'APPLIED_MANUALLY', 'WITHDRAWN'],
  SENT: ['REPLIED', 'INTERVIEW', 'OFFER', 'REJECTED', 'GHOSTED', 'WITHDRAWN'],
  APPLIED_MANUALLY: ['REPLIED', 'INTERVIEW', 'OFFER', 'REJECTED', 'GHOSTED', 'WITHDRAWN'],
  REPLIED: ['INTERVIEW', 'OFFER', 'REJECTED', 'WITHDRAWN'],
  GHOSTED: ['REPLIED', 'INTERVIEW', 'OFFER', 'REJECTED', 'WITHDRAWN'],
  INTERVIEW: ['OFFER', 'REJECTED', 'WITHDRAWN'],
};

const ANSWERED: readonly ApplicationStatus[] = ['REPLIED', 'INTERVIEW', 'OFFER', 'REJECTED'];
const WEEKS = 8;

/** Every figure on the Stats tab comes from the same applications, so the totals agree. */
function applicationStats() {
  const sentApps = db.applications.filter((a) => Boolean(a.sentAt) || a.status === 'APPLIED_MANUALLY');
  const answered = (a: Application) => ANSWERED.includes(a.status);
  const start = new Date();
  start.setUTCHours(0, 0, 0, 0);
  start.setUTCDate(start.getUTCDate() - start.getUTCDay() - 7 * (WEEKS - 1));
  const weeklyRows = Array.from({ length: WEEKS }, (_, i) => {
    const from = new Date(start);
    from.setUTCDate(start.getUTCDate() + i * 7);
    const to = new Date(from);
    to.setUTCDate(from.getUTCDate() + 7);
    const inWeek = sentApps.filter((a) => {
      const at = new Date(a.sentAt ?? a.createdAt).getTime();
      return at >= from.getTime() && at < to.getTime();
    });
    return {
      weekStart: from.toISOString().slice(0, 10),
      applications: inWeek.length,
      responses: inWeek.filter(answered).length,
    };
  });
  const bySourceMap = new Map<string, { sent: number; responses: number; interviews: number }>();
  for (const a of sentApps) {
    const key = a.source ?? 'manual';
    const cur = bySourceMap.get(key) ?? { sent: 0, responses: 0, interviews: 0 };
    bySourceMap.set(key, {
      sent: cur.sent + 1,
      responses: cur.responses + (answered(a) ? 1 : 0),
      interviews: cur.interviews + (a.status === 'INTERVIEW' || a.status === 'OFFER' ? 1 : 0),
    });
  }
  const responses = sentApps.filter(answered).length;
  const interviews = sentApps.filter((a) => a.status === 'INTERVIEW' || a.status === 'OFFER').length;
  const rate = (n: number, d: number) => (d === 0 ? 0 : Math.round((n / d) * 100) / 100);
  return {
    weekly: weeklyRows,
    sent: sentApps.length,
    responses,
    responseRate: rate(responses, sentApps.length),
    interviewsWithin21Days: interviews,
    interviewRate: rate(interviews, sentApps.length),
    bySource: [...bySourceMap.entries()]
      .sort(([, a], [, b]) => b.sent - a.sent)
      .map(([key, v]) => ({
        key,
        sent: v.sent,
        responses: v.responses,
        interviewsWithinWindow: v.interviews,
        responseRate: rate(v.responses, v.sent),
      })),
  };
}

const approveKeys = new Map<string, BulkApprove>();
/** The stages an application must have passed to be where it is; the sample data keeps only the last. */
function historyOf(app: Application) {
  const steps: { to: string; at: string }[] = [{ to: 'PROPOSED', at: app.createdAt }];
  const out = app.channel === 'EMAIL' || app.status === 'SENT' ? 'SENT' : 'APPLIED_MANUALLY';
  if (app.sentAt) steps.push({ to: out, at: app.sentAt });
  if (!steps.some((s) => s.to === app.status))
    steps.push({ to: app.status, at: app.updatedAt ?? app.sentAt ?? app.createdAt });
  return steps.map((s, i) => ({
    from: steps[i - 1]?.to ?? null,
    to: s.to,
    actor: 'USER',
    note: null,
    occurredAt: s.at,
  }));
}

/** What each application was before its last move, for Undo. */
const lastMove = new Map<string, Pick<Application, 'status' | 'updatedAt'>>();

const appNotFound = () => problem(404, 'not-found', 'Application not found.');

const applications: HttpHandler[] = [
  http.get(
    api('/applications/stats'),
    authed(({ userId }) => {
      const byStatus: Partial<Record<ApplicationStatus, number>> = {};
      for (const a of db.applications) byStatus[a.status] = (byStatus[a.status] ?? 0) + 1;
      return HttpResponse.json({
        dailyCap: dailyCap(userId),
        approvedToday: db.approvedToday,
        capResetsAt: capResetsAt(),
        ...applicationStats(),
        byStatus,
        interviewWindowDays: 21,
        byCvVersion: [],
      });
    }),
  ),
  http.get(
    api('/applications/follow-ups/due'),
    authed(() =>
      HttpResponse.json(
        db.followUps.filter((f) => new Date(f.dueAt).getTime() <= Date.now() && f.status !== 'DONE'),
      ),
    ),
  ),
  http.post(
    api('/applications/follow-ups/:id/done'),
    authed<{ id: string }>(({ params }) => {
      const f = db.followUps.find((x) => x.id === params.id);
      if (!f) return problem(404, 'not-found', 'Follow-up not found.');
      db.followUps = db.followUps.filter((x) => x.id !== params.id);
      return HttpResponse.json({ id: f.id, applicationId: f.applicationId, dueAt: f.dueAt, status: 'DONE' });
    }),
  ),
  http.post(
    api('/applications/follow-ups/:id/snooze'),
    authed<{ id: string }>(async ({ request, params }) => {
      const f = db.followUps.find((x) => x.id === params.id);
      if (!f) return problem(404, 'not-found', 'Follow-up not found.');
      const days = Number((await readJson(request)).days);
      f.dueAt = new Date(Date.now() + days * 86_400_000).toISOString();
      return HttpResponse.json({
        id: f.id,
        applicationId: f.applicationId,
        dueAt: f.dueAt,
        status: 'SCHEDULED',
      });
    }),
  ),
  http.get(
    api('/applications/gmail'),
    authed(() =>
      HttpResponse.json({
        linked: db.gmailLinked,
        linkedAt: db.gmailLinked ? new Date(Date.now() - 3 * 86_400_000).toISOString() : null,
        scope: db.gmailLinked ? 'https://www.googleapis.com/auth/gmail.send' : null,
        configured: true,
        sender: db.gmailLinked ? PERSON.email : null,
      }),
    ),
  ),
  http.get(
    api('/applications/gmail/connect'),
    authed(() => {
      // The real answer is Google's consent page; the mock links straight away and comes back.
      db.gmailLinked = true;
      return HttpResponse.json({ url: '/settings?gmail=linked#gmail' });
    }),
  ),
  http.delete(
    api('/applications/gmail'),
    authed(() => {
      db.gmailLinked = false;
      return new HttpResponse(null, { status: 204 });
    }),
  ),
  http.post(
    api('/applications/approve'),
    authed(async ({ request, userId }) => {
      const key = request.headers.get('Idempotency-Key');
      if (key && approveKeys.has(key)) return HttpResponse.json(approveKeys.get(key));
      const ids = strs((await readJson(request)).ids);
      if (ids.length === 0) return problem(400, 'validation', 'Choose at least one application.');
      const results = [...new Set(ids)].map((id) => approveOne(id, userId));
      const answer: BulkApprove = {
        results,
        approved: results.filter((r) => r.outcome === 'APPROVED' || r.outcome === 'SENT').map((r) => r.id),
        capReached: results.some((r) => r.outcome === 'CAP_REACHED'),
        dailyCap: dailyCap(userId),
        approvedToday: db.approvedToday,
        capResetsAt: capResetsAt(),
      };
      if (key) approveKeys.set(key, answer);
      return HttpResponse.json(answer);
    }),
  ),
  http.get(
    api('/applications'),
    authed(({ request }) => {
      const url = new URL(request.url);
      const status = url.searchParams.get('status');
      const postingId = url.searchParams.get('postingId');
      const items = db.applications.filter(
        (a) => (!status || a.status === status) && (!postingId || a.postingId === postingId),
      );
      return HttpResponse.json(page(items, url, 100));
    }),
  ),
  http.post(
    api('/applications'),
    authed(async ({ request }) => {
      const body = await readJson(request);
      const p = db.postings.find((x) => x.id === body.postingId);
      if (!p) return problem(404, 'not-found', 'Posting not found.');
      if (db.applications.some((a) => a.postingId === p.id && a.status === 'PROPOSED')) {
        return problem(409, 'already-proposed', 'This posting is already in your review queue.');
      }
      const channel = p.applyChannel ?? 'UNKNOWN';
      const latestCv = db.cvVersions.find((v) => v.postingId === p.id && v.status === 'READY');
      const app: Application = {
        id: nextId('app'),
        postingId: p.id,
        cvVersionId: str(body.cvVersionId) || (latestCv?.id ?? null),
        channel,
        target: channel === 'EMAIL' ? (p.applyEmail ?? null) : (p.applyUrl ?? null),
        applyUrl: channel === 'EMAIL' ? null : (p.applyUrl ?? null),
        status: 'PROPOSED',
        coverNote: str(body.coverNote) || null,
        createdAt: now(),
        updatedAt: null,
        approvedAt: null,
        sentAt: null,
        postingTitle: p.title,
        companyName: p.companyName,
        source: p.source,
        fitScore: null,
        proposedBy: 'USER',
        sendState: null,
        lastSendError: null,
      };
      db.applications.unshift(app);
      return HttpResponse.json(app, { status: 201 });
    }),
  ),
  http.post(
    api('/applications/applied'),
    authed(async ({ request }) => {
      // Same rules as the server: create it as applied, move a waiting one, leave a later one alone.
      const body = await readJson(request);
      const p = db.postings.find((x) => x.id === body.postingId);
      const existing = db.applications.find((a) => a.postingId === body.postingId);
      if (existing) {
        if (existing.status === 'PROPOSED' || existing.status === 'APPROVED') {
          existing.status = 'APPLIED_MANUALLY';
          existing.sentAt = now();
          existing.updatedAt = now();
        }
        return HttpResponse.json(existing);
      }
      if (!p) return problem(404, 'not-found', 'Posting not found.');
      const channel = p.applyChannel ?? 'UNKNOWN';
      const app: Application = {
        id: nextId('app'),
        postingId: p.id,
        cvVersionId: db.cvVersions.find((v) => v.postingId === p.id && v.status === 'READY')?.id ?? null,
        channel,
        target: channel === 'EMAIL' ? (p.applyEmail ?? null) : (p.applyUrl ?? null),
        applyUrl: channel === 'EMAIL' ? null : (p.applyUrl ?? null),
        status: 'APPLIED_MANUALLY',
        coverNote: null,
        createdAt: now(),
        updatedAt: now(),
        approvedAt: null,
        sentAt: now(),
        postingTitle: p.title,
        companyName: p.companyName,
        source: p.source,
        fitScore: null,
        proposedBy: 'USER',
        sendState: null,
        lastSendError: null,
      };
      db.applications.unshift(app);
      return HttpResponse.json(app, { status: 201 });
    }),
  ),
  http.get(
    api('/applications/:id'),
    authed<{ id: string }>(({ params }) => {
      const app = db.applications.find((a) => a.id === params.id);
      if (!app) return appNotFound();
      return HttpResponse.json({
        ...app,
        history: historyOf(app),
        followUps: db.followUps
          .filter((f) => f.applicationId === app.id)
          .map((f) => ({ id: f.id, applicationId: f.applicationId, dueAt: f.dueAt, status: 'DUE' })),
        ghostSuggested: db.followUps.some((f) => f.applicationId === app.id && f.ghostSuggested),
      });
    }),
  ),
  http.patch(
    api('/applications/:id'),
    authed<{ id: string }>(async ({ request, params }) => {
      const app = db.applications.find((a) => a.id === params.id);
      if (!app) return appNotFound();
      if (app.status !== 'PROPOSED') {
        return problem(409, 'not-proposed', 'Only an application waiting for review can be edited.');
      }
      const note = str((await readJson(request)).coverNote).trim();
      app.coverNote = note || null;
      app.updatedAt = now();
      return HttpResponse.json(app);
    }),
  ),
  http.post(
    api('/applications/:id/approve'),
    authed<{ id: string }>(({ params, userId }) => {
      const r = approveOne(params.id, userId);
      if (r.outcome === 'NOT_FOUND') return appNotFound();
      if (r.outcome === 'NOT_APPROVABLE')
        return problem(409, 'not-approvable', r.detail ?? 'Not approvable.');
      if (r.outcome === 'CAP_REACHED') return problem(409, 'daily-cap-reached', r.detail ?? 'Cap reached.');
      if (r.outcome === 'BLOCKED') {
        return problem(409, r.type?.split('/').pop() ?? 'blocked', r.detail ?? 'Blocked.');
      }
      return HttpResponse.json({ ...r.application, outcome: r.outcome, detail: r.detail ?? null });
    }),
  ),
  http.post(
    api('/applications/:id/skip'),
    authed<{ id: string }>(({ params }) => {
      const app = db.applications.find((a) => a.id === params.id);
      if (!app) return appNotFound();
      if (app.status !== 'PROPOSED')
        return problem(409, 'not-proposed', 'Only a proposed application can be skipped.');
      app.status = 'WITHDRAWN';
      app.updatedAt = now();
      return HttpResponse.json(app);
    }),
  ),
  http.post(
    api('/applications/:id/undo'),
    authed<{ id: string }>(({ params }) => {
      const app = db.applications.find((a) => a.id === params.id);
      if (!app) return appNotFound();
      const before = lastMove.get(app.id);
      if (!before) return problem(409, 'nothing-to-undo', 'There is no change to take back.');
      lastMove.delete(app.id);
      Object.assign(app, before);
      return HttpResponse.json(app);
    }),
  ),
  http.put(
    api('/applications/:id/notes'),
    authed<{ id: string }>(async ({ request, params }) => {
      const app = db.applications.find((a) => a.id === params.id);
      if (!app) return appNotFound();
      app.notes = str((await readJson(request)).notes).trim() || null;
      return HttpResponse.json(app);
    }),
  ),
  http.put(
    api('/applications/:id/applied-on'),
    authed<{ id: string }>(async ({ request, params }) => {
      const app = db.applications.find((a) => a.id === params.id);
      if (!app) return appNotFound();
      const on = str((await readJson(request)).on);
      if (!/^\d{4}-\d{2}-\d{2}$/.test(on) || Date.parse(on) > Date.now())
        return problem(400, 'invalid-date', 'Pick a day in the last year, today included.');
      app.sentAt = new Date(Math.min(Date.parse(`${on}T12:00:00Z`), Date.now())).toISOString();
      app.updatedAt = app.sentAt;
      return HttpResponse.json(app);
    }),
  ),
  http.put(
    api('/applications/:id/interview'),
    authed<{ id: string }>(async ({ request, params }) => {
      const app = db.applications.find((a) => a.id === params.id);
      if (!app) return appNotFound();
      app.interviewAt = str((await readJson(request)).at) || null;
      return HttpResponse.json(app);
    }),
  ),
  http.post(
    api('/applications/:id/status'),
    authed<{ id: string }>(async ({ request, params }) => {
      const to = str((await readJson(request)).status) as ApplicationStatus;
      const app = db.applications.find((a) => a.id === params.id);
      if (!app) return appNotFound();
      if (to === 'APPROVED' || to === 'PROPOSED') {
        return problem(409, 'use-approve', 'Approve it from the review queue.');
      }
      if (to === 'SENT' && !(app.status === 'APPROVED' && app.sendState === 'UNCERTAIN')) {
        return problem(409, 'invalid-transition', 'Applications are marked sent when the email goes out.');
      }
      if (!TRANSITIONS[app.status]?.includes(to)) {
        return problem(409, 'invalid-transition', `It cannot move from ${app.status} to ${to}.`);
      }
      lastMove.set(app.id, { status: app.status, updatedAt: app.updatedAt });
      app.status = to;
      if (to === 'SENT') app.sendState = 'SENT';
      app.updatedAt = now();
      if (!['SENT', 'APPLIED_MANUALLY'].includes(to)) {
        db.followUps = db.followUps.filter((f) => f.applicationId !== app.id);
      }
      return HttpResponse.json(app);
    }),
  ),
];

const LIVE_TITLES = [
  'New hot match: Junior Backend Engineer at Felucca Mobility',
  'Apply now: AI Engineer Intern at Siwa Robotics',
  'Corniche Commerce replied to your application',
];

/**
 * The demo sends a few live notifications so the bell can be seen working, then stops. Without a cap
 * the count climbed past 9 within minutes and every page load started its own feed.
 */
const LIVE_LIMIT = 3;
let liveSent = 0;

const notifications: HttpHandler[] = [
  http.get(
    api('/notifications/stream'),
    authed(({ request }) => {
      const enc = new TextEncoder();
      const signal = request.signal;
      const stream = new ReadableStream<Uint8Array>({
        async start(controller) {
          controller.enqueue(enc.encode(': connected\n\n'));
          try {
            while (mockConfig.liveNotifications && liveSent < LIVE_LIMIT) {
              await sleep(90_000, signal);
              if (liveSent >= LIVE_LIMIT) break;
              const n = liveSent;
              liveSent += 1;
              const kind = n % 3 === 1 ? 'APPLY_NOW' : n % 3 === 2 ? 'REPLY' : 'MATCH';
              const item: Notification = {
                id: nextId('ntf'),
                kind,
                title: LIVE_TITLES[n % LIVE_TITLES.length] ?? 'New match',
                body: kind === 'APPLY_NOW' ? 'Fit 88, posted 3 minutes ago.' : null,
                deepLink: kind === 'REPLY' ? '/applications?tab=tracker' : '/matches?band=TOP',
                postingId: null,
                sentAt: now(),
                readAt: null,
              };
              db.notifications.unshift(item);
              controller.enqueue(enc.encode(sseFrame('notification', item)));
            }
            await sleep(24 * 60 * 60_000, signal);
          } catch {
            try {
              controller.close();
            } catch {
              /* already closed */
            }
          }
        },
      });
      return new HttpResponse(stream, { headers: SSE_HEADERS });
    }),
  ),
  http.get(
    api('/notifications/unread-count'),
    authed(() => HttpResponse.json({ count: db.notifications.filter((x) => !x.readAt).length })),
  ),
  http.get(
    api('/notifications/preferences'),
    authed(() => HttpResponse.json(db.notificationPrefs)),
  ),
  http.put(
    api('/notifications/preferences'),
    authed(async ({ request }) => {
      const body = (await request.json()) as Omit<NotificationPrefs, 'email'>;
      if (body.applyNowMinFit < 50 || body.applyNowMinFit > 100) {
        return problem(400, 'validation', 'The apply-now threshold must be between 50 and 100.');
      }
      if (!/^\d{2}:\d{2}$/.test(body.digestTime))
        return problem(400, 'validation', 'Use HH:mm for the digest time.');
      // The digest address is the account email; the client cannot change it here.
      db.notificationPrefs = { ...body, email: db.notificationPrefs.email ?? null };
      return HttpResponse.json(db.notificationPrefs);
    }),
  ),
  http.get(
    api('/notifications'),
    authed(({ request }) => HttpResponse.json(notificationList(new URL(request.url)))),
  ),
  http.post(
    api('/notifications/read-all'),
    authed(() => {
      for (const x of db.notifications) x.readAt ??= now();
      return new HttpResponse(null, { status: 204 });
    }),
  ),
  http.post(
    api('/notifications/:id/read'),
    authed<{ id: string }>(({ params }) => {
      const x = db.notifications.find((y) => y.id === params.id);
      if (x) x.readAt ??= now();
      return new HttpResponse(null, { status: 204 });
    }),
  ),
  http.get(
    api('/channels/web-push/key'),
    authed(() =>
      // A well-formed but made-up VAPID public key: the mock never pushes.
      HttpResponse.json({
        publicKey: 'BNbxGYNMhEIi9zrneh7mqV4oUanjLUK3m-mYZBc62frMKrEoMk88r3Lk596T0ck9xlT-lpY3MZfX0CZ8ip4Zbw0',
      }),
    ),
  ),
  http.post(
    api('/channels/telegram/bind'),
    authed(() => {
      const code = nextId('tg').slice(-8).toUpperCase();
      db.telegramBinds.set(code, { polls: 0, createdAt: Date.now() });
      return HttpResponse.json(
        {
          code,
          link: `https://t.me/JobRadarBot?start=${code}`,
          status: 'PENDING',
          expiresAt: new Date(Date.now() + 10 * 60_000).toISOString(),
          channelId: null,
        },
        { status: 201 },
      );
    }),
  ),
  http.get(
    api('/channels/telegram/bind/:code'),
    authed<{ code: string }>(({ params }) => {
      const bind = db.telegramBinds.get(params.code);
      if (!bind) return problem(404, 'not-found', 'That link code is unknown or expired.');
      bind.polls += 1;
      // The mock pretends the user pressed Start in the bot after a couple of polls.
      let channelId: string | null = null;
      if (bind.polls >= 2) {
        let channel = db.channels.find((c) => c.kind === 'TELEGRAM');
        if (!channel) {
          channel = {
            id: nextId('chn'),
            kind: 'TELEGRAM',
            target: 'Telegram chat',
            enabled: true,
            disabledReason: null,
            createdAt: now(),
          };
          db.channels.push(channel);
        }
        channelId = channel.id;
      }
      return HttpResponse.json({
        code: params.code,
        link: `https://t.me/JobRadarBot?start=${params.code}`,
        status: channelId ? 'BOUND' : 'PENDING',
        expiresAt: new Date(bind.createdAt + 10 * 60_000).toISOString(),
        channelId,
      });
    }),
  ),
  http.get(
    api('/channels'),
    authed(() => HttpResponse.json(db.channels)),
  ),
  http.post(
    api('/channels'),
    authed(async ({ request }) => {
      const body = await readJson(request);
      const kind = str(body.kind) as ChannelKind;
      const target = str(body.target).trim();
      if (kind === 'TELEGRAM') {
        return problem(
          400,
          'use-telegram-bind',
          'Link Telegram through the bot instead of typing a chat id.',
        );
      }
      if (kind === 'WEB_PUSH') {
        const keys = body.keys as { p256dh?: string; auth?: string } | undefined;
        if (!keys?.p256dh || !keys.auth)
          return problem(400, 'validation', 'Web Push needs the subscription keys.');
      }
      if (!target) return problem(400, 'validation', 'Enter where to send notifications.');
      const channel: Channel = {
        id: nextId('chn'),
        kind,
        target: kind === 'WEB_PUSH' ? new URL(target).host : target,
        enabled: body.enabled !== false,
        disabledReason: null,
        createdAt: now(),
      };
      db.channels.push(channel);
      return HttpResponse.json(channel, { status: 201 });
    }),
  ),
  http.put(
    api('/channels/:id'),
    authed<{ id: string }>(async ({ request, params }) => {
      const body = await readJson(request);
      const channel = db.channels.find((c) => c.id === params.id);
      if (!channel) return problem(404, 'not-found', 'Channel not found.');
      if (typeof body.target === 'string' && channel.kind !== 'TELEGRAM' && channel.kind !== 'WEB_PUSH') {
        channel.target = body.target;
      }
      if (typeof body.enabled === 'boolean') {
        channel.enabled = body.enabled;
        channel.disabledReason = body.enabled ? null : 'Turned off by you';
      }
      return HttpResponse.json(channel);
    }),
  ),
  http.delete(
    api('/channels/:id'),
    authed<{ id: string }>(({ params }) => {
      db.channels = db.channels.filter((c) => c.id !== params.id);
      return new HttpResponse(null, { status: 204 });
    }),
  ),
  http.post(
    api('/channels/:id/test'),
    authed<{ id: string }>(({ params }) => {
      const channel = db.channels.find((c) => c.id === params.id);
      if (!channel) return problem(404, 'not-found', 'Channel not found.');
      if (!channel.enabled) return problem(409, 'channel-disabled', 'Turn the channel on before testing it.');
      return new HttpResponse(null, { status: 202 });
    }),
  ),
];

const agent: HttpHandler[] = [
  http.get(
    api('/agent'),
    authed(({ request }) =>
      HttpResponse.json(
        page(
          [...db.conversations.values()]
            .map((c) => c.summary)
            .sort((a, b) => (b.updatedAt ?? b.createdAt).localeCompare(a.updatedAt ?? a.createdAt)),
          new URL(request.url),
          50,
        ),
      ),
    ),
  ),
  http.post(
    api('/agent'),
    authed(async ({ request }) => {
      const body = await readJson(request);
      const summary = {
        id: nextId('cnv'),
        title: str(body.title) || 'New conversation',
        // DEFAULT is accepted as an alias and stored as GENERAL.
        mode: body.mode === 'CV_BUILDER' ? ('CV_BUILDER' as const) : ('GENERAL' as const),
        createdAt: now(),
        updatedAt: now(),
      };
      db.conversations.set(summary.id, { summary, messages: [] });
      return HttpResponse.json(summary, { status: 201 });
    }),
  ),
  http.get(
    api('/agent/:id'),
    authed<{ id: string }>(({ params }) => {
      const c = db.conversations.get(params.id);
      return c
        ? HttpResponse.json({ ...c.summary, messages: c.messages })
        : problem(404, 'not-found', 'Conversation not found.');
    }),
  ),
  http.delete(
    api('/agent/:id'),
    authed<{ id: string }>(({ params }) => {
      db.conversations.delete(params.id);
      return new HttpResponse(null, { status: 204 });
    }),
  ),
  http.post(
    api('/agent/:id/messages'),
    authed<{ id: string }>(async ({ request, params, userId }) => {
      if (!db.conversations.has(params.id)) return problem(404, 'not-found', 'Conversation not found.');
      const body = await readJson(request);
      if (!str(body.content).trim()) return problem(400, 'validation', 'Write a message first.');
      const stream = agentReply(params.id, str(body.content), userId, request.signal);
      return new HttpResponse(stream, { headers: SSE_HEADERS });
    }),
  ),
];

const llm: HttpHandler[] = [
  http.get(
    api('/llm/usage'),
    authed(({ request }) => {
      const days = Math.max(1, Math.min(30, Number(new URL(request.url).searchParams.get('days') ?? 30)));
      const usage = seedUsage();
      const from = new Date(Date.now() - (days - 1) * 86_400_000).toISOString().slice(0, 10);
      const rows = usage.rows.filter((r) => r.day >= from);
      return HttpResponse.json({
        ...usage,
        from,
        rows,
        totalCostUsd: Number(rows.reduce((t, r) => t + r.costUsd, 0).toFixed(4)),
        totalCalls: rows.reduce((t, r) => t + r.calls, 0),
      });
    }),
  ),
];

/** The ATS boards the mock recognises, by the same link shapes as ingestion-service's AtsDetector. */
const MOCK_BOARDS: [RegExp, string][] = [
  // Matched against "host/path" of the parsed URL, anchored at both ends of the host.
  [/^(?:job-)?boards\.greenhouse\.io\/([A-Za-z0-9_-]+)/, 'greenhouse'],
  [/^jobs\.lever\.co\/([A-Za-z0-9_-]+)/, 'lever'],
  [/^jobs\.ashbyhq\.com\/([A-Za-z0-9_.-]+)/, 'ashby'],
  [/^apply\.workable\.com\/([A-Za-z0-9_-]+)/, 'workable-board'],
  [/^(?:jobs|careers)\.smartrecruiters\.com\/([A-Za-z0-9_-]+)/, 'smartrecruiters'],
  [/^([a-z0-9-]+)\.recruitee\.com(?:\/|$)/, 'recruitee'],
];

const ingestionSources: HttpHandler[] = [
  // The demo cannot fetch pages, so a company site answers with what a typical home page says.
  http.post(
    api('/postings/company-site'),
    authed(async ({ request }) => {
      const body = await readJson(request);
      const url = str(body.url).trim();
      if (!/^https?:\/\//i.test(url)) return problem(400, 'invalid-request', 'url must be an http(s) link');
      const host = new URL(url).hostname.replace(/^www\./, '');
      if (/linkedin|indeed|glassdoor/.test(host)) {
        return problem(422, 'host-not-fetched', `${host} does not allow automated reading`);
      }
      const name = (host.split('.')[0] ?? host).replace(/^./, (c) => c.toUpperCase());
      return HttpResponse.json({
        url,
        name,
        description: `${name} builds software for businesses across Egypt and the Gulf.`,
        contactEmails: [`careers@${host}`],
      });
    }),
  ),
  http.post(
    api('/sources/track'),
    authed(async ({ request }) => {
      const body = await readJson(request);
      const url = str(body.url).trim();
      if (!/^https?:\/\//i.test(url)) return problem(400, 'invalid-request', 'url must be an http(s) link');
      // The demo cannot fetch pages, so a company site is read as if it embedded a Greenhouse board.
      const parsed = new URL(url);
      const host = parsed.hostname.replace(/^www\./, '');
      const where = `${host}${parsed.pathname}`;
      const hit = MOCK_BOARDS.map(([re, type]) => [re.exec(where)?.[1], type] as const).find(
        ([token]) => token,
      );
      if (!hit && /example|test|localhost/.test(host)) {
        return problem(
          422,
          'no-careers-board',
          'No job board found',
          `this page does not link to a known job board. The page lists these addresses for applicants: careers@${host}`,
        );
      }
      const [token, type] = hit ?? [host.split('.')[0] ?? host, 'greenhouse'];
      const key = `${type}:${(token ?? '').toLowerCase()}`;
      const existing = db.sources.find((s) => s.key === key);
      if (existing) return HttpResponse.json(existing, { status: 200 });
      const created = {
        key,
        type,
        enabled: true,
        configured: true,
        schedule: 'PT6H',
        rateLimitPerMinute: 4,
        lastRunAt: null,
        blockedUntil: null,
        lastRun: null,
        paused: false,
        health: 'WAITING',
        companyName: str(body.companyName).trim() || (token ?? null),
        tracked: true,
        careersPage: url,
        contactEmails: [] as string[],
      };
      db.sources.push(created);
      return HttpResponse.json(created, { status: 201 });
    }),
  ),
  http.get(
    api('/sources'),
    authed(() => HttpResponse.json({ items: db.sources })),
  ),
  http.get(
    api('/sources/stats'),
    authed(({ userId }) => {
      if (!isAdmin(userId)) return problem(403, 'forbidden', 'Only an admin can see this.');
      const counted = db.sources
        .filter((s) => s.lastRun && s.lastRun.fetched > 0)
        .map((s) => ({
          key: s.key,
          openJobs: Math.round((s.lastRun?.fetched ?? 0) * 0.8),
          newToday: s.lastRun?.created ?? 0,
        }));
      return HttpResponse.json({
        lastRefreshAt: new Date(Date.now() - 18 * 60_000).toISOString(),
        openJobs: counted.reduce((sum, s) => sum + s.openJobs, 0),
        newToday: counted.reduce((sum, s) => sum + s.newToday, 0),
        sources: counted,
      });
    }),
  ),
  http.put(
    api('/sources/:key/paused'),
    authed<{ key: string }>(async ({ request, params, userId }) => {
      const user = [...db.users.values()].find((u) => u.id === userId);
      if (!user?.roles.includes('ADMIN'))
        return problem(403, 'forbidden', 'Only an admin can pause a source.');
      const source = db.sources.find((s) => s.key === params.key);
      if (!source) return problem(404, 'not-found', 'No such source.');
      const paused = (await readJson(request)).paused === true;
      source.paused = paused;
      source.enabled = !paused;
      source.health = paused ? 'PAUSED' : source.lastRun ? 'OK' : 'WAITING';
      return new HttpResponse(null, { status: 204 });
    }),
  ),
];

export const handlers: HttpHandler[] = [
  ...identity,
  ...invites,
  ...admin,
  ...profile,
  ...matching,
  ...tailoring,
  ...applications,
  ...notifications,
  ...agent,
  ...llm,
  ...ingestionSources,
];

export { DEMO_USER_ID };
