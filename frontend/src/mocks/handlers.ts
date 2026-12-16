import { http, HttpResponse, type HttpHandler, type PathParams } from 'msw';
import type { ApplicationStatus } from '@/api/applications';
import type { Band } from '@/api/common';
import type { BaseCv, Bullet, CvHeader, Preferences, Track } from '@/api/profile';
import type { Channel, Notification, NotificationPrefs } from '@/api/notifications';
import { agentReply } from './agentScript';
import { mockConfig } from './config';
import { DEMO_USER_ID, INVITE_CODE, db, issueTokens, nextId, profileFor, userIdForRefresh } from './db';
import { PDF_DRAFTS, SEED_BULLETS, seedProfile, seedUsage, toMatch } from './seed';
import { SSE_HEADERS, api, currentUser, latency, page, problem, sleep, sseFrame, unauthorized } from './util';

type Json = Record<string, unknown>;
const str = (v: unknown, fallback = ''): string => (typeof v === 'string' ? v : fallback);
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
  const cvReady = new Set(db.cvVersions.map((v) => v.postingId));
  return db.postings.filter((p) => !db.hidden.has(p.id)).map((p) => toMatch(p, db.saved, cvReady));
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
        role: 'USER',
        createdAt: now(),
      };
      db.users.set(email, user);
      db.profiles.set(user.id, seedProfile(user.id, true));
    }
    return HttpResponse.json(issueTokens(user.id));
  }),
  http.post(api('/auth/register'), async ({ request }) => {
    await latency();
    const body = await readJson(request);
    const email = str(body.email).trim().toLowerCase();
    if (str(body.inviteCode).trim().toUpperCase() !== INVITE_CODE) {
      return problem(
        400,
        'invalid-invite',
        'That invite code is not valid.',
        'Check the code in your invite and try again.',
      );
    }
    if (db.users.has(email)) return problem(409, 'email-taken', 'An account with this email already exists.');
    const user = {
      id: nextId('usr'),
      email,
      displayName: str(body.displayName) || null,
      role: 'USER' as const,
      createdAt: now(),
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
    return HttpResponse.json(issueTokens(userId));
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
  http.delete(
    api('/users/me'),
    authed(({ userId }) => {
      for (const [email, u] of db.users) if (u.id === userId) db.users.delete(email);
      db.profiles.delete(userId);
      return new HttpResponse(null, { status: 204 });
    }),
  ),
];

const P = '/profile/me';
const profile: HttpHandler[] = [
  http.get(
    api(P),
    authed(({ userId }) => HttpResponse.json(profileFor(userId))),
  ),
  http.put(
    api(`${P}/preferences`),
    authed(async ({ request, userId }) => {
      const prefs = (await request.json()) as Preferences;
      profileFor(userId).preferences = prefs;
      return HttpResponse.json(prefs);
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
  http.post(
    api(`${P}/onboarding/complete`),
    authed(({ userId }) => {
      profileFor(userId).onboardedAt = now();
      return new HttpResponse(null, { status: 204 });
    }),
  ),
  http.post(
    api(`${P}/bullets`),
    authed(async ({ request, userId }) => {
      const body = await readJson(request);
      const bullet: Bullet = {
        id: nextId('blt'),
        section: body.section as Bullet['section'],
        group: (body.group as string | null | undefined) ?? null,
        text: str(body.text),
        tags: [],
        skills: [],
        metrics: [],
        priority: 0,
        archived: false,
      };
      profileFor(userId).bullets.push(bullet);
      return HttpResponse.json(bullet, { status: 201 });
    }),
  ),
  http.put(
    api(`${P}/bullets/order`),
    authed(async ({ request, userId }) => {
      const body = await readJson(request);
      const ids = (body.ids as string[] | undefined) ?? [];
      const p = profileFor(userId);
      const others = p.bullets.filter((b) => !ids.includes(b.id));
      const ordered = ids.map((id) => p.bullets.find((b) => b.id === id)).filter((b): b is Bullet => !!b);
      p.bullets = [...others, ...ordered];
      return new HttpResponse(null, { status: 204 });
    }),
  ),
  http.patch(
    api(`${P}/bullets/:id`),
    authed<{ id: string }>(async ({ request, params, userId }) => {
      const body = await readJson(request);
      const bullet = profileFor(userId).bullets.find((b) => b.id === params.id);
      if (!bullet) return problem(404, 'not-found', 'Bullet not found.');
      if (typeof body.text === 'string') bullet.text = body.text;
      if (typeof body.archived === 'boolean') bullet.archived = body.archived;
      if (typeof body.section === 'string') bullet.section = body.section as Bullet['section'];
      return HttpResponse.json(bullet);
    }),
  ),
  http.get(
    api(`${P}/drafts`),
    authed(() => HttpResponse.json({ items: db.drafts })),
  ),
  http.post(
    api(`${P}/drafts/:id/confirm`),
    authed<{ id: string }>(async ({ request, params, userId }) => {
      const body = await readJson(request);
      const draft = db.drafts.find((d) => d.id === params.id);
      if (!draft) return problem(404, 'not-found', 'Draft not found.');
      db.drafts = db.drafts.filter((d) => d.id !== params.id);
      const bullet: Bullet = {
        id: nextId('blt'),
        section: (body.section as Bullet['section'] | undefined) ?? draft.section,
        group: (body.group as string | null | undefined) ?? draft.group ?? null,
        text: str(body.text, draft.text),
        tags: [],
        skills: [],
        metrics: [],
        priority: 0,
        archived: false,
      };
      profileFor(userId).bullets.push(bullet);
      return HttpResponse.json(bullet);
    }),
  ),
  http.delete(
    api(`${P}/drafts/:id`),
    authed<{ id: string }>(({ params }) => {
      db.drafts = db.drafts.filter((d) => d.id !== params.id);
      return new HttpResponse(null, { status: 204 });
    }),
  ),
  http.post(
    api(`${P}/import/cv-pdf`),
    authed(async ({ request }) => {
      const form = await request.formData();
      const file = form.get('file');
      if (!(file instanceof File) || !file.name.toLowerCase().endsWith('.pdf')) {
        return problem(415, 'unsupported-file', 'Upload a PDF file.');
      }
      await sleep(mockConfig.latencyMs * 4, request.signal).catch(() => undefined);
      const drafts = PDF_DRAFTS.map((d) => ({ ...d, id: nextId('drf') }));
      db.drafts.push(...drafts);
      return HttpResponse.json({
        drafts,
        header: {
          fullName: 'Demo Student',
          email: 'demo@example.com',
          location: 'Cairo, Egypt',
          headline: 'Computer engineering student',
        },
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
      const seeded = seedProfile(userId, true);
      const current = profileFor(userId);
      const next = {
        ...seeded,
        onboardedAt: current.onboardedAt ?? null,
        bullets: SEED_BULLETS.map((b) => ({ ...b })),
      };
      db.profiles.set(userId, next);
      return HttpResponse.json(next);
    }),
  ),
  http.get(
    api(`${P}/suggestions`),
    authed(() => HttpResponse.json({ items: db.suggestions })),
  ),
  http.post(
    api(`${P}/suggestions/:id/accept`),
    authed<{ id: string }>(async ({ request, params, userId }) => {
      const body = await readJson(request);
      const s = db.suggestions.find((x) => x.id === params.id);
      if (!s) return problem(404, 'not-found', 'Suggestion not found.');
      if (s.flags.length && body.acknowledgedFlags !== true) {
        return problem(
          422,
          'flags-not-acknowledged',
          'Confirm the new skills or numbers are true before accepting.',
        );
      }
      db.suggestions = db.suggestions.filter((x) => x.id !== s.id);
      const bullet = profileFor(userId).bullets.find((b) => b.id === s.bulletId);
      if (bullet) bullet.text = s.after;
      return HttpResponse.json(bullet ?? { id: s.bulletId, section: 'PROJECTS', text: s.after });
    }),
  ),
  http.post(
    api(`${P}/suggestions/:id/reject`),
    authed<{ id: string }>(({ params }) => {
      db.suggestions = db.suggestions.filter((x) => x.id !== params.id);
      return new HttpResponse(null, { status: 204 });
    }),
  ),
  http.post(
    api(`${P}/base-cvs`),
    authed(async ({ request, userId }) => {
      const body = (await request.json()) as Omit<BaseCv, 'id'>;
      const cv = { ...body, id: nextId('bcv') };
      profileFor(userId).baseCvs.push(cv);
      return HttpResponse.json(cv, { status: 201 });
    }),
  ),
  http.put(
    api(`${P}/base-cvs/:id`),
    authed<{ id: string }>(async ({ request, params, userId }) => {
      const cv = (await request.json()) as BaseCv;
      const p = profileFor(userId);
      p.baseCvs = p.baseCvs.map((c) => (c.id === params.id ? cv : c));
      return HttpResponse.json(cv);
    }),
  ),
  http.delete(
    api(`${P}/base-cvs/:id`),
    authed<{ id: string }>(({ params, userId }) => {
      const p = profileFor(userId);
      p.baseCvs = p.baseCvs.filter((c) => c.id !== params.id);
      return new HttpResponse(null, { status: 204 });
    }),
  ),
  http.post(
    api(`${P}/tracks`),
    authed(async ({ request, userId }) => {
      const body = (await request.json()) as Omit<Track, 'id'>;
      const track = { ...body, id: nextId('trk') };
      profileFor(userId).tracks.push(track);
      return HttpResponse.json(track, { status: 201 });
    }),
  ),
  http.put(
    api(`${P}/tracks/:id`),
    authed<{ id: string }>(async ({ request, params, userId }) => {
      const track = (await request.json()) as Track;
      const p = profileFor(userId);
      p.tracks = p.tracks.map((t) => (t.id === params.id ? track : t));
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

const matching: HttpHandler[] = [
  http.get(
    api('/matches/stats'),
    authed(() => {
      const today: Partial<Record<Band, number>> = {};
      const total: Partial<Record<Band, number>> = {};
      for (const m of allMatches()) {
        total[m.band] = (total[m.band] ?? 0) + 1;
        if (m.ageMinutes < 24 * 60) today[m.band] = (today[m.band] ?? 0) + 1;
      }
      return HttpResponse.json({
        today,
        total,
        lastScoredAt: new Date(Date.now() - 4 * 60_000).toISOString(),
      });
    }),
  ),
  http.get(
    api('/matches'),
    authed(({ request }) => {
      const url = new URL(request.url);
      const band = url.searchParams.get('band');
      const trackId = url.searchParams.get('trackId');
      const remote = url.searchParams.get('remote');
      const minFit = Number(url.searchParams.get('minFit') ?? 0);
      const items = allMatches()
        .filter((m) => (!band || m.band === band) && (!trackId || m.trackId === trackId))
        .filter((m) => (!remote || m.remotePolicy === remote) && (m.fitScore ?? 0) >= minFit)
        .sort((a, b) => b.priority - a.priority)
        .map(
          ({
            explanation: _e,
            eligible: _el,
            ineligibleReason: _ir,
            embeddingFit: _ef,
            rankerScore: _rs,
            llmFit: _lf,
            ...summary
          }) => summary,
        );
      return HttpResponse.json(page(items, url));
    }),
  ),
  http.get(
    api('/matches/:id'),
    authed<{ id: string }>(({ params }) => {
      const m = allMatches().find((x) => x.postingId === params.id);
      return m
        ? HttpResponse.json(m)
        : problem(404, 'not-found', 'This posting is no longer in your matches.');
    }),
  ),
  http.post(
    api('/matches/:id/feedback'),
    authed<{ id: string }>(async ({ request, params }) => {
      const body = await readJson(request);
      if (body.kind === 'SAVED') db.saved.add(params.id);
      if (body.kind === 'HIDDEN' || body.kind === 'SKIPPED') db.hidden.add(params.id);
      return new HttpResponse(null, { status: 204 });
    }),
  ),
  http.get(
    api('/postings/:id'),
    authed<{ id: string }>(({ params }) => {
      const p = db.postings.find((x) => x.id === params.id);
      if (!p) return problem(404, 'not-found', 'Posting not found.');
      const { track: _t, fit: _f, ageMinutes: _a, reason: _r, ...posting } = p;
      return HttpResponse.json(posting);
    }),
  ),
];

const MINI_PDF = `%PDF-1.4
1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj
2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj
3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 595 842]/Contents 4 0 R/Resources<</Font<</F1 5 0 R>>>>>>endobj
4 0 obj<</Length 58>>stream
BT /F1 18 Tf 72 770 Td (JobRadar mock CV - sample data) Tj ET
endstream endobj
5 0 obj<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>endobj
trailer<</Root 1 0 R>>
%%EOF`;

const tailoring: HttpHandler[] = [
  http.post(
    api('/cv'),
    authed(async ({ request, userId }) => {
      const body = await readJson(request);
      const postingId = str(body.postingId);
      const p = db.postings.find((x) => x.id === postingId);
      if (!p) return problem(404, 'not-found', 'Posting not found.');
      await sleep(mockConfig.latencyMs * 3, request.signal).catch(() => undefined);
      const prof = profileFor(userId);
      const version = {
        id: nextId('cv'),
        postingId,
        baseCvId: (body.baseCvId as string | null | undefined) ?? prof.tracks[p.track]?.baseCvId ?? null,
        bulletIds: prof.bullets.slice(0, 7).map((b) => b.id),
        atsScore: Math.min(96, p.fit + 6),
        pdfUrl: null,
        status: 'READY' as const,
        createdAt: now(),
        postingTitle: p.title,
        companyName: p.companyName,
      };
      db.cvVersions.unshift(version);
      return HttpResponse.json(version, { status: 201 });
    }),
  ),
  http.get(
    api('/cv'),
    authed(({ request }) => {
      const postingId = new URL(request.url).searchParams.get('postingId');
      return HttpResponse.json({
        items: db.cvVersions.filter((v) => !postingId || v.postingId === postingId),
      });
    }),
  ),
  http.get(
    api('/cv/:id/pdf'),
    authed(() => new HttpResponse(MINI_PDF, { headers: { 'Content-Type': 'application/pdf' } })),
  ),
  http.get(
    api('/cv/:id'),
    authed<{ id: string }>(({ params }) => {
      const v = db.cvVersions.find((x) => x.id === params.id);
      return v ? HttpResponse.json(v) : problem(404, 'not-found', 'CV version not found.');
    }),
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

function weekly() {
  const weeks = [4, 7, 5, 9, 6, 11, 8, 6];
  const responses = [1, 1, 0, 2, 1, 3, 2, 1];
  const start = new Date();
  start.setUTCDate(start.getUTCDate() - start.getUTCDay() - 7 * 7);
  return weeks.map((applications, i) => {
    const d = new Date(start);
    d.setUTCDate(start.getUTCDate() + i * 7);
    return { weekStart: d.toISOString().slice(0, 10), applications, responses: responses[i] ?? 0 };
  });
}

const applications: HttpHandler[] = [
  http.get(
    api('/applications/stats'),
    authed(({ userId }) => {
      const byStatus: Partial<Record<ApplicationStatus, number>> = {};
      for (const a of db.applications) byStatus[a.status] = (byStatus[a.status] ?? 0) + 1;
      const reset = new Date();
      reset.setHours(24, 0, 0, 0);
      return HttpResponse.json({
        dailyCap: profileFor(userId).preferences?.dailyApplicationCap ?? 10,
        approvedToday: db.approvedToday,
        capResetsAt: reset.toISOString(),
        weekly: weekly(),
        responseRate: 0.21,
        interviewsWithin21Days: 3,
        byStatus,
      });
    }),
  ),
  http.get(
    api('/applications'),
    authed(({ request }) => {
      const url = new URL(request.url);
      const status = url.searchParams.get('status');
      const items = db.applications.filter((a) => !status || a.status === status);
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
      const app = {
        id: nextId('app'),
        postingId: p.id,
        cvVersionId: (body.cvVersionId as string | null | undefined) ?? null,
        channel: p.applyChannel ?? null,
        target: p.applyUrl ?? null,
        status: 'PROPOSED' as const,
        coverNote: (body.coverNote as string | undefined) ?? null,
        createdAt: now(),
        updatedAt: null,
        approvedAt: null,
        sentAt: null,
        postingTitle: p.title,
        companyName: p.companyName,
        fitScore: p.fit,
        proposedBy: 'USER' as const,
      };
      db.applications.unshift(app);
      return HttpResponse.json(app, { status: 201 });
    }),
  ),
  http.post(
    api('/applications/:id/approve'),
    authed<{ id: string }>(({ params, userId }) => {
      const app = db.applications.find((a) => a.id === params.id);
      if (!app) return problem(404, 'not-found', 'Application not found.');
      if (app.status !== 'PROPOSED') return HttpResponse.json(app);
      const cap = profileFor(userId).preferences?.dailyApplicationCap ?? 10;
      if (db.approvedToday >= cap) {
        return problem(
          409,
          'daily-cap-reached',
          'You reached today’s approval limit.',
          `Your daily cap is ${String(cap)}. It resets at midnight.`,
        );
      }
      db.approvedToday += 1;
      app.status = 'APPROVED';
      app.approvedAt = now();
      app.updatedAt = now();
      return HttpResponse.json(app);
    }),
  ),
  http.post(
    api('/applications/:id/status'),
    authed<{ id: string }>(async ({ request, params }) => {
      const body = await readJson(request);
      const app = db.applications.find((a) => a.id === params.id);
      if (!app) return problem(404, 'not-found', 'Application not found.');
      app.status = body.status as ApplicationStatus;
      app.updatedAt = now();
      return HttpResponse.json(app);
    }),
  ),
];

const LIVE_TITLES = [
  'New hot match: Junior Backend Engineer at Felucca Mobility',
  'Apply now: AI Engineer Intern at Siwa Robotics',
  'Corniche Commerce replied to your application',
];

const notifications: HttpHandler[] = [
  http.get(
    api('/notifications/stream'),
    authed(({ request }) => {
      const enc = new TextEncoder();
      const signal = request.signal;
      let n = 0;
      const stream = new ReadableStream<Uint8Array>({
        async start(controller) {
          controller.enqueue(enc.encode(': connected\n\n'));
          try {
            while (mockConfig.liveNotifications) {
              await sleep(45_000, signal);
              const kind = n % 3 === 1 ? 'APPLY_NOW' : n % 3 === 2 ? 'REPLY' : 'MATCH';
              const item: Notification = {
                id: nextId('ntf'),
                kind,
                title: LIVE_TITLES[n % LIVE_TITLES.length] ?? 'New match',
                body: kind === 'APPLY_NOW' ? 'Fit 88, posted 3 minutes ago.' : null,
                deepLink: kind === 'REPLY' ? '/applications?tab=tracker' : '/matches?band=HOT',
                postingId: null,
                sentAt: now(),
                readAt: null,
              };
              db.notifications.unshift(item);
              controller.enqueue(enc.encode(sseFrame('notification', item)));
              n += 1;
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
    api('/notifications/preferences'),
    authed(() => HttpResponse.json(db.notificationPrefs)),
  ),
  http.put(
    api('/notifications/preferences'),
    authed(async ({ request }) => {
      db.notificationPrefs = (await request.json()) as NotificationPrefs;
      return HttpResponse.json(db.notificationPrefs);
    }),
  ),
  http.get(
    api('/notifications'),
    authed(({ request }) => {
      const url = new URL(request.url);
      return HttpResponse.json({
        ...page(db.notifications, url, 30),
        unreadCount: db.notifications.filter((x) => !x.readAt).length,
      });
    }),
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
    api('/channels'),
    authed(() => HttpResponse.json(db.channels)),
  ),
  http.post(
    api('/channels'),
    authed(async ({ request }) => {
      const body = (await request.json()) as Omit<Channel, 'id'>;
      if (!body.target.trim()) return problem(400, 'validation', 'Enter where to send notifications.');
      const channel = { ...body, id: nextId('chn') };
      db.channels.push(channel);
      return HttpResponse.json(channel, { status: 201 });
    }),
  ),
  http.put(
    api('/channels/:id'),
    authed<{ id: string }>(async ({ request, params }) => {
      const channel = (await request.json()) as Channel;
      db.channels = db.channels.map((c) => (c.id === params.id ? channel : c));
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
    authed(() => new HttpResponse(null, { status: 202 })),
  ),
];

const agent: HttpHandler[] = [
  http.get(
    api('/agent'),
    authed(() =>
      HttpResponse.json({
        items: [...db.conversations.values()]
          .map((c) => c.summary)
          .sort((a, b) => (b.updatedAt ?? b.createdAt).localeCompare(a.updatedAt ?? a.createdAt)),
      }),
    ),
  ),
  http.post(
    api('/agent'),
    authed(async ({ request }) => {
      const body = await readJson(request);
      const summary = {
        id: nextId('cnv'),
        title: str(body.title) || 'New conversation',
        mode: body.mode === 'CV_BUILDER' ? ('CV_BUILDER' as const) : ('DEFAULT' as const),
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
    authed<{ id: string }>(async ({ request, params }) => {
      if (!db.conversations.has(params.id)) return problem(404, 'not-found', 'Conversation not found.');
      const body = await readJson(request);
      const stream = agentReply(params.id, str(body.content), request.signal);
      return new HttpResponse(stream, { headers: SSE_HEADERS });
    }),
  ),
];

const llm: HttpHandler[] = [
  http.get(
    api('/llm/usage'),
    authed(({ request }) => {
      const days = Number(new URL(request.url).searchParams.get('days') ?? 30);
      const usage = seedUsage();
      return HttpResponse.json({ ...usage, days: usage.days.slice(-Math.max(1, Math.min(30, days))) });
    }),
  ),
];

export const handlers: HttpHandler[] = [
  ...identity,
  ...profile,
  ...matching,
  ...tailoring,
  ...applications,
  ...notifications,
  ...agent,
  ...llm,
];

export { DEMO_USER_ID };
