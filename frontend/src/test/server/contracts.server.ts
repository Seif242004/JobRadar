import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { adminApi } from '@/api/admin';
import { agentApi } from '@/api/agent';
import { applicationsApi } from '@/api/applications';
import { identityApi } from '@/api/identity';
import { ingestionApi } from '@/api/ingestion';
import { llmApi } from '@/api/llm';
import { matchingApi } from '@/api/matching';
import { notificationsApi } from '@/api/notifications';
import { profileApi } from '@/api/profile';
import { tailoringApi } from '@/api/tailoring';
import { ApiError } from '@/lib/http/errors';
import { session } from '@/lib/http/session';

/**
 * Every call the website makes, answered by a real server and read with the website's own schemas. An answer
 * the site cannot read throws a ContractError and fails here, instead of telling a person "the server sent
 * something this app does not understand yet" after a tap that did work.
 *
 * Runs with `npm run test:server` against a throwaway server and database (see vitest.server.config.ts).
 */

const run = Date.now().toString(36);
const PASSWORD = 'Invented-Pass-123';
const newPerson = (name: string) => ({
  email: `${name}-${run}@example.com`,
  password: PASSWORD,
  displayName: `Test ${name}`,
  inviteCode: 'test-only',
});

/** What the site asked for so far, so a call nobody checks is named at the end. */
const called = new Set<string>();
function watched<T extends object>(name: string, api: T): T {
  return new Proxy(api, {
    get(target, key, receiver) {
      const value: unknown = Reflect.get(target, key, receiver);
      if (typeof value === 'function') called.add(`${name}.${String(key)}`);
      return value;
    },
  });
}
const apis = {
  admin: adminApi,
  agent: agentApi,
  applications: applicationsApi,
  identity: identityApi,
  ingestion: ingestionApi,
  llm: llmApi,
  matching: matchingApi,
  notifications: notificationsApi,
  profile: profileApi,
  tailoring: tailoringApi,
};
const admin = watched('admin', adminApi);
const agent = watched('agent', agentApi);
const applications = watched('applications', applicationsApi);
const identity = watched('identity', identityApi);
const ingestion = watched('ingestion', ingestionApi);
const llm = watched('llm', llmApi);
const matching = watched('matching', matchingApi);
const notifications = watched('notifications', notificationsApi);
const profile = watched('profile', profileApi);
const tailoring = watched('tailoring', tailoringApi);

/**
 * For a call this server is right to refuse (no Google account, no AI key): the refusal must be one of these,
 * said in words. Anything else, a ContractError above all, fails.
 */
async function answersOr(statuses: number[], call: Promise<unknown>) {
  try {
    await call;
  } catch (error) {
    if (!(error instanceof ApiError)) throw error;
    expect(statuses, error.message).toContain(error.status);
    expect(error.problem.detail ?? error.problem.title).toBeTruthy();
  }
}

async function addJob(title: string, companyName: string, extra: { applyUrl?: string; email?: string } = {}) {
  return ingestion.addManual({
    title,
    companyName: `${companyName} ${run}`,
    ...(extra.applyUrl ? { applyUrl: extra.applyUrl } : {}),
    text:
      `${title} at ${companyName}, Cairo, Egypt. Full time. We look for a junior backend developer who knows ` +
      `Java, Spring Boot, SQL and Docker. You build REST services, write tests and review code with the team. ` +
      `Ref ${run}. ${extra.email ? `Send your CV to ${extra.email}.` : ''}`,
  });
}

beforeAll(async () => {
  await identity.register(newPerson('backend'));
});
afterAll(() => {
  session.clear();
});

describe('the account', () => {
  it('reads and changes the person', async () => {
    expect((await identity.me()).displayName).toBe('Test backend');
    expect((await identity.updateMe({ displayName: 'Test Backend' })).displayName).toBe('Test Backend');
    await identity.signOutOthers();
    await identity.changePassword(PASSWORD, `${PASSWORD}4`);
    await identity.logout();
    await identity.login(`backend-${run}@example.com`, `${PASSWORD}4`);
  });
});

describe('the profile', () => {
  it('fills a new account the way sign-up does', async () => {
    const fresh = await profile.get();
    await profile.saveFields(['TECH']);
    await profile.saveHeader({ ...fresh.header, fullName: 'Test Backend', location: 'Cairo, Egypt' });
    await profile.addBullet({
      section: 'EXPERIENCE',
      group: 'Backend Intern · Invented Co',
      text: 'Built REST services in Java and Spring Boot with SQL and tests.',
    });
    expect(
      await profile.addBullets([
        { section: 'PROJECT', group: 'Library app', text: 'Wrote a Docker setup for a library app in Java.' },
        { section: 'PROJECT', group: 'Library app', text: 'Designed the SQL schema of a library app.' },
        { section: 'PROJECT', group: 'Library app', text: 'Added automated tests and a build pipeline.' },
        { section: 'SKILL', group: 'Skills', text: 'Java, Spring Boot, SQL, Docker, Git' },
      ]),
    ).toBe(4);
    const { onboardingCompletedAt: _, aiConsent: __, ...prefs } = fresh.preferences;
    await profile.savePreferences({
      ...prefs,
      roles: ['Backend Developer'],
      levels: ['INTERN', 'JUNIOR'],
      cities: ['Cairo'],
      remote: ['REMOTE', 'HYBRID', 'ONSITE'],
      jobTypes: ['FULL_TIME', 'INTERNSHIP'],
    });
    await profile.saveExclusions(['senior']);
    expect((await profile.saveAiConsent(true)).aiConsent).toBe(true);
    expect((await profile.saveAiConsent(false)).aiConsent).toBe(false);
    await profile.preferencesFromCv();
  });

  it('keeps tracks, CVs and lines', async () => {
    const lines = await profile.bullets();
    const ids = lines.map((b) => b.id);
    const cv = await profile.createBaseCv({ name: 'Backend', bulletIds: ids });
    await profile.renameBaseCv(cv.id, 'Backend CV');
    await profile.setBaseCvBullets(cv.id, ids.slice(0, 2));
    const track = await profile.createTrack({
      name: 'Backend',
      roles: ['Backend Developer'],
      keywords: ['java'],
      baseCvId: cv.id,
      active: true,
    });
    await profile.updateTrack({ ...track, name: 'Backend roles' });
    await profile.reorderBullets([...ids].reverse());
    const first = lines[0]!;
    await profile.updateBullet(first.id, { section: first.section, group: first.group, text: first.text });
    await profile.archiveBullet(first.id);
    await profile.restoreBullet(first.id);
    const extra = await profile.addBullet({ section: 'OTHER', text: 'Speaks Arabic and English at work.' });
    await profile.deleteBullet(extra.id);
    const spare = await profile.createTrack({ name: 'Spare', roles: [], keywords: [], active: true });
    await profile.deleteTrack(spare.id);
    const spareCv = await profile.createBaseCv({ name: 'Spare', bulletIds: [] });
    await profile.deleteBaseCv(spareCv.id);
  });

  it('answers the drafts and suggestions screens', async () => {
    await profile.drafts();
    await profile.suggestions();
    await answersOr([400, 404, 409], profile.confirmDrafts([crypto.randomUUID()]));
    await answersOr([400, 404], profile.discardDrafts([crypto.randomUUID()]));
    await answersOr([404], profile.acceptSuggestion(crypto.randomUUID(), true));
    await answersOr([404], profile.rejectSuggestion(crypto.randomUUID()));
    await answersOr([400, 415, 422], profile.importCvPdf(new File(['not a PDF'], 'cv.pdf')));
    await answersOr([400, 422], profile.importV1Json({}));
  });

  it('finishes sign-up', async () => {
    await profile.onboarding();
    await profile.completeOnboarding();
    expect((await profile.get()).preferences.onboardingCompletedAt).toBeTruthy();
  });
});

describe('approving in the review queue', () => {
  it('approves one job to apply on its site, and says so', async () => {
    const job = await addJob('Junior Backend Developer', 'Invented Site Co', {
      applyUrl: `https://jobs.example.com/${run}/1`,
    });
    const app = await applications.propose({ postingId: job.id, coverNote: 'A short note.' });
    expect(app.status).toBe('PROPOSED');
    await applications.updateCoverNote(app.id, 'A better note.');
    const answer = await applications.approveMany([app.id]);
    expect(answer.results[0]).toMatchObject({ id: app.id, outcome: 'APPROVED' });
    expect(answer.results[0]?.application?.status).toBe('APPROVED');
    // A second tap changes nothing and is still an answer the site can read.
    expect((await applications.approveMany([app.id])).results[0]?.outcome).toBe('UNCHANGED');
    expect((await applications.approve(app.id)).status).toBe('APPROVED');
  });

  it('answers for every kind of item in one selection', async () => {
    const site = await addJob('Java Developer', 'Invented Web Co', {
      applyUrl: `https://jobs.example.com/${run}/2`,
    });
    const mail = await addJob('Junior Java Engineer', 'Invented Mail Co', { email: 'jobs@invented.example' });
    const bare = await addJob('Backend Trainee', 'Invented Bare Co');
    const gone = await addJob('Platform Intern', 'Invented Gone Co', {
      applyUrl: `https://jobs.example.com/${run}/3`,
    });
    const kept = [];
    for (const job of [site, mail, bare, gone]) kept.push(await applications.propose({ postingId: job.id }));
    const passed = kept.at(-1)!;
    await applications.skip(passed.id);
    const missing = crypto.randomUUID();
    const answer = await applications.approveMany([...kept.map((a) => a.id), missing]);
    const outcome = (id: string) => answer.results.find((r) => r.id === id)?.outcome;
    expect(answer.results).toHaveLength(kept.length + 1);
    expect(outcome(kept[0]!.id)).toBe('APPROVED');
    expect(outcome(passed.id)).toBe('NOT_APPROVABLE');
    expect(outcome(missing)).toBe('NOT_FOUND');
    // Mail cannot leave without a linked Gmail account: refused in words, not sent.
    expect(kept[1]?.channel).toBe('EMAIL');
    expect(outcome(kept[1]!.id)).toBe('BLOCKED');
  });

  it('answers every tracker action', async () => {
    const job = await addJob('Software Engineer Intern', 'Invented Track Co', {
      applyUrl: `https://jobs.example.com/${run}/4`,
    });
    const app = await applications.markApplied(job.id, 'Applied on the site');
    await applications.forPosting(job.id);
    await applications.appliedOn(app.id, new Date(Date.now() - 86_400_000).toISOString().slice(0, 10));
    await applications.saveNotes(app.id, 'Spoke to someone.');
    await applications.setStatus(app.id, 'REPLIED');
    await applications.setStatus(app.id, 'INTERVIEW');
    await applications.saveInterview(app.id, new Date(Date.now() + 3 * 86_400_000).toISOString());
    await applications.setStatus(app.id, 'OFFER');
    expect((await applications.undo(app.id)).status).toBe('INTERVIEW');
    expect((await applications.get(app.id)).history.length).toBeGreaterThan(2);
    await applications.list({});
    await applications.listAll();
    await applications.stats();
    await applications.followUpsDue();
    await answersOr([404], applications.followUpDone(crypto.randomUUID()));
    await answersOr([404], applications.followUpLater(crypto.randomUUID(), 3));
    await applications.gmail();
    await answersOr([409, 503], applications.gmailConnect());
    await answersOr([404, 409], applications.gmailDisconnect());
  });
});

describe('jobs and matches', () => {
  it('reads the lists, one job and the search', async () => {
    const job = await addJob('Junior Backend Engineer', 'Invented Match Co', {
      applyUrl: `https://jobs.example.com/${run}/5`,
    });
    await ingestion.posting(job.id);
    // Scoring happens behind the answer; the site itself waits the same way.
    let match = null;
    for (let i = 0; i < 40 && !match; i++) {
      match = await matching.detail(job.id).catch((e: unknown) => {
        if (e instanceof ApiError && e.status === 404) return null;
        throw e;
      });
      if (!match) await new Promise((r) => setTimeout(r, 500));
    }
    expect(match?.fitScore).toBeGreaterThan(0);
    for (const sort of ['BEST', 'NEWEST', 'CLOSING'] as const) await matching.list({ sort });
    await matching.list({
      country: ['EG'],
      remoteAnywhere: true,
      remote: ['HYBRID'],
      kind: ['INTERNSHIP'],
      seniority: ['JUNIOR'],
      field: ['SOFTWARE'],
      q: 'java',
      postedWithinDays: 7,
      students: true,
      salary: true,
    });
    await matching.facets();
    await matching.stats();
    for (const kind of ['SAVED', 'SKIPPED', 'HIDDEN', 'APPLIED'] as const)
      await matching.feedback(job.id, kind);
    await matching.list({ hidden: true });
    await matching.list({ saved: true });
    await matching.clearFeedback(job.id);
    await answersOr([503], matching.search('backend java'));
    await tailoring.ats(job.id);
    await tailoring.list({ postingId: job.id });
    const cv = await tailoring.tailorAndWait(job.id);
    expect(cv.status, cv.error ?? '').toBe('READY');
    expect((await tailoring.pdf(cv.id)).size).toBeGreaterThan(1000);
    expect(called.has('tailoring.tailorAndWait')).toBe(true);
    await tailoring.tailor(job.id);
    await tailoring.get(cv.id);
  });

  it('refuses in words what needs an AI key or the open web', async () => {
    const job = { title: 'Junior Backend Engineer', company: 'Invented Co', text: 'Java and SQL.' };
    await answersOr(
      [403, 409, 503],
      tailoring.cvPlan({
        job,
        cv: { summary: '', skills: [{ label: 'Code', items: ['Java'] }], entries: [] },
      }),
    );
    await answersOr([403, 409, 503], tailoring.cvLine({ kind: 'BULLET', text: 'Built a service in Java.' }));
    await answersOr(
      [403, 409, 503],
      tailoring.coldEmail({
        job,
        sender: {
          name: 'Test',
          headline: '',
          summary: '',
          skills: ['Java'],
          highlights: ['Built a service.'],
        },
        company: null,
      }),
    );
    await answersOr([400, 422, 502, 503, 504], ingestion.companySite('https://nowhere.invalid'));
    await answersOr([400, 422, 502, 503, 504], ingestion.track('https://nowhere.invalid/jobs'));
    await ingestion.sources();
  });
});

describe('alerts and the copilot', () => {
  it('reads and changes alerts', async () => {
    await notifications.list();
    await notifications.unreadCount();
    const prefs = await notifications.preferences();
    await notifications.savePreferences(prefs);
    await notifications.channels();
    const channel = await notifications.addChannel({ kind: 'NTFY', target: `invented-${run}` });
    await notifications.updateChannel({ ...channel, enabled: false });
    // Never the real one: it would send a message to an outside service.
    await answersOr([404], notifications.testChannel(crypto.randomUUID()));
    await notifications.deleteChannel(channel.id);
    await answersOr([409, 503], notifications.telegramBind());
    await answersOr([404], notifications.telegramBindStatus('nothing'));
    await answersOr([404, 409, 503], notifications.webPushKey());
    await answersOr([404], notifications.markRead(crypto.randomUUID()));
    await notifications.markAllRead();
    const stop = new AbortController();
    await notifications.stream(stop.signal);
    stop.abort();
  });

  it('keeps chats', async () => {
    const chat = await agent.create({ title: 'Test' });
    const stop = new AbortController();
    await answersOr([403, 409, 503], agent.send(chat.id, { content: 'Hello' }, stop.signal));
    stop.abort();
    await agent.list();
    await agent.get(chat.id);
    await agent.remove(chat.id);
    await llm.usage(30);
  });
});

describe('the admin page', () => {
  it('reads people, sources and invites', async () => {
    await identity.logout();
    const known = { email: 'admin@example.com', password: PASSWORD };
    await identity
      .login(known.email, known.password)
      .catch(() => identity.register({ ...known, displayName: 'Admin', inviteCode: 'test-only' }));
    await admin.overview();
    await admin.people('test');
    const { items } = await identity.invites();
    expect(Array.isArray(items)).toBe(true);
    const invite = await identity.createInvite({ expiresInDays: 7 });
    await identity.revokeInvite(invite.code);
    await ingestion.sourceStats();
    const source = (await ingestion.sources())[0]!;
    await ingestion.setPaused(source.key, true);
    await ingestion.setPaused(source.key, false);
    await identity.logout();
  });

  it('deletes an account', async () => {
    await identity.register(newPerson('leaver'));
    await identity.deleteMe();
  });
});

describe('this file', () => {
  it('checks every call the website can make', () => {
    const all = Object.entries(apis).flatMap(([name, api]) => Object.keys(api).map((k) => `${name}.${k}`));
    expect(all.filter((k) => !called.has(k))).toEqual([]);
  });
});
