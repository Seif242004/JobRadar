import type { Source } from '@/api/ingestion';
import type { Application, DueFollowUp } from '@/api/applications';
import { fitLevelOf, type CareerField, type MatchBand } from '@/api/common';
import type { Posting } from '@/api/ingestion';
import type { MatchDetail } from '@/api/matching';
import type { Channel, Notification, NotificationPrefs } from '@/api/notifications';
import type { Profile, Suggestion } from '@/api/profile';
import type { CvVersion } from '@/api/tailoring';
import type { AgentMessage, ConversationSummary } from '@/api/agent';
import { facetsOf } from './facets';
import { mockId, pick, rng } from './random';
import { BUSINESS } from './students/business';
import { FINANCE } from './students/finance';
import { MECHATRONICS } from './students/mechatronics';
import { TECH } from './students/tech';
import type { Student } from './students/types';

/**
 * Sample data for mock mode: an invented student or graduate in Cairo, invented companies (generic names, no
 * real brands), and ~48 postings spread from minutes to three weeks old across three tracks. There is one
 * person for each field people can choose (students/); the tech student is here, and is who the tests use.
 */

const MIN = 60_000;
const iso = (msAgo: number) => new Date(Date.now() - msAgo).toISOString();
/** On the hour, some days ahead. */
const inDays = (days: number, hour: number) => {
  const at = new Date(Date.now() + days * 86_400_000);
  at.setHours(hour, 0, 0, 0);
  return at.toISOString();
};

const LOCATIONS = [
  { location: 'Cairo, Egypt', remote: 'HYBRID' },
  { location: 'New Cairo, Egypt', remote: 'ONSITE' },
  { location: 'Smart Village, Giza', remote: 'HYBRID' },
  { location: 'Alexandria, Egypt', remote: 'ONSITE' },
  { location: 'Remote (Egypt)', remote: 'REMOTE' },
  { location: 'Remote (EMEA)', remote: 'REMOTE' },
] as const;

const SOURCES = ['greenhouse', 'lever', 'workable', 'ashby', 'remotive', 'gmail-alert'] as const;
const CHANNEL_BY_SOURCE: Record<string, string> = {
  greenhouse: 'ATS',
  lever: 'ATS',
  workable: 'ATS',
  ashby: 'ATS',
  remotive: 'WEB',
  'gmail-alert': 'EMAIL',
};

/** The second half of a reason: what the place and fit mean for this student. */
function placeNote(location: string, remote: string, fit: number): string {
  if (remote === 'REMOTE') return 'Remote from Egypt is allowed.';
  if (location.startsWith('Alexandria')) return 'It is on-site in Alexandria, outside your main city.';
  if (fit < 60) return 'It asks for more experience than your CV shows.';
  return remote === 'HYBRID' ? 'Hybrid in greater Cairo fits your preferences.' : 'On-site in greater Cairo.';
}

function describe(cast: Student, title: string, company: string, track: number): string {
  return [
    `${company} is hiring a ${title} to join ${cast.team} in Egypt.`,
    '',
    'What you will do',
    ...cast.duties.map((duty) => `- ${duty}`),
    '',
    'What we look for',
    `- Solid fundamentals and hands-on ${cast === TECH ? 'projects with' : 'practice in'} ${cast.tracks[track]?.asks ?? ''}`,
    '- Final-year student or graduate from the last two years',
    '- Clear written English; Arabic is a plus',
    '',
    'We offer mentorship, a learning budget and flexible hours.',
  ].join('\n');
}

export interface MockPosting extends Posting {
  track: number;
  fit: number;
  ageMinutes: number;
  reason: string;
}

function bandOf(fit: number, ageMinutes: number, deadline: string | null): MatchBand {
  if (deadline && new Date(deadline).getTime() - Date.now() < 5 * 24 * 60 * MIN) return 'DEADLINE';
  if (fit >= 75 && ageMinutes <= 240) return 'HOT';
  if (fit >= 60 && ageMinutes <= 4 * 24 * 60) return 'WARM';
  return 'BACKLOG';
}

export function seedPostings(cast: Student = TECH): MockPosting[] {
  const r = rng(2027);
  const out: MockPosting[] = [];
  for (let i = 0; i < 48; i++) {
    const track = i % 7 === 0 ? 2 : i % 3 === 1 ? 1 : 0;
    // Ages: a handful in the last two hours, most within a week, a tail to three weeks.
    const bucket = r();
    const ageMinutes =
      i < 7
        ? Math.round(3 + r() * 150)
        : bucket < 0.35
          ? Math.round(120 + r() * 1300)
          : bucket < 0.8
            ? Math.round(1440 + r() * 8000)
            : Math.round(10000 + r() * 19000);
    const fit = Math.round(Math.min(97, Math.max(28, (i < 7 ? 78 : 45) + r() * 40 - (track === 2 ? 8 : 0))));
    const company = pick(r, cast.companies);
    const title = pick(r, cast.tracks[track].titles);
    const loc = pick(r, cast.places ?? LOCATIONS);
    const source = pick(r, SOURCES);
    const flags: string[] = [];
    if (r() < 0.08) flags.push('UNREALISTIC_PAY');
    if (r() < 0.06) flags.push('VAGUE_DESCRIPTION');
    if (r() < 0.04) flags.push('FREE_EMAIL_DOMAIN_FOR_COMPANY');
    const deadline =
      i % 11 === 5 ? new Date(Date.now() + (2 + (i % 3)) * 24 * 60 * MIN).toISOString().slice(0, 10) : null;
    const applyChannel = CHANNEL_BY_SOURCE[source] ?? 'WEB';
    const slug = company.toLowerCase().replace(/[^a-z]+/g, '-');
    out.push({
      id: mockId('post', i + 1),
      source,
      externalId: `${source}-${10000 + i}`,
      companyName: company,
      title,
      location: loc.location,
      remotePolicy: loc.remote,
      level: title.includes('Intern') ? 'INTERN' : 'JUNIOR',
      jobType: title.includes('Intern') ? 'INTERNSHIP' : 'FULL_TIME',
      description: describe(cast, title, company, track),
      applyUrl: applyChannel === 'EMAIL' ? null : `https://careers.example.com/${slug}/${10000 + i}`,
      applyChannel,
      applyEmail: applyChannel === 'EMAIL' ? `careers@${slug}.example.com` : null,
      sourceUrl: `https://jobs.example.com/${source}/${10000 + i}`,
      postedAt: iso(ageMinutes * MIN + 20 * MIN),
      firstSeenAt: iso(ageMinutes * MIN),
      lastSeenAt: iso(Math.min(ageMinutes, 60) * MIN),
      closedAt: null,
      deadline,
      trust: { score: flags.length ? 0.55 : 0.9 + r() * 0.1, flags, lowTrust: flags.length > 1 },
      contactEmails: [],
      track,
      fit,
      ageMinutes,
      reason: `${pick(r, cast.tracks[track].reasons)} ${placeNote(loc.location, loc.remote, fit)}`,
    });
  }
  out.push(...studentPostings(cast, out.length));
  return out;
}

/**
 * Hand-written postings that cover the student filters (working student, internships, graduate
 * programmes, part-time) and a few countries and levels the random ones never reach.
 */
function studentPostings(cast: Student, start: number): MockPosting[] {
  const day = 24 * 60;
  return cast.postings.map((row, k): MockPosting => {
    const i = start + k;
    const slug = row.company.toLowerCase().replace(/[^a-z]+/g, '-');
    const intern = /intern|student|trainee/i.test(row.title);
    const early = intern || /graduate/i.test(row.title);
    return {
      id: mockId('post', i + 1),
      source: row.email ? 'workable' : 'greenhouse',
      externalId: `extra-${10000 + i}`,
      companyName: row.company,
      title: row.title,
      location: row.location,
      remotePolicy: row.remote,
      level: intern ? 'INTERN' : /senior/i.test(row.title) ? 'SENIOR' : 'JUNIOR',
      jobType: /intern/i.test(row.title)
        ? 'INTERNSHIP'
        : /part-time|student|werkstudent/i.test(row.title)
          ? 'PART_TIME'
          : 'FULL_TIME',
      description: `${row.company} is hiring a ${row.title}.\n\n${row.body}`,
      applyUrl: row.email ? null : `https://careers.example.com/${slug}/${10000 + i}`,
      applyChannel: row.email ? 'EMAIL' : 'ATS',
      applyEmail: row.email ?? null,
      sourceUrl: `https://jobs.example.com/${slug}/${10000 + i}`,
      postedAt: iso(row.age * MIN + 20 * MIN),
      firstSeenAt: iso(row.age * MIN),
      lastSeenAt: iso(Math.min(row.age, 60) * MIN),
      closedAt: null,
      deadline: row.deadlineDays
        ? new Date(Date.now() + row.deadlineDays * day * MIN).toISOString().slice(0, 10)
        : null,
      trust: { score: 0.93, flags: [], lowTrust: false },
      contactEmails: [],
      track: row.track,
      fit: row.fit,
      ageMinutes: row.age,
      reason: early
        ? `${openTo(cast, row.title)} ${cast.tracks[row.track]?.studentFit ?? ''}`.trim()
        : 'Asks for more experience than your CV shows, kept here in case you want it.',
    };
  });
}

function openTo(cast: Student, title: string): string {
  if (cast.graduates.includes('Expected')) return 'Open to students like you.';
  return /working student|\(students\)/i.test(title)
    ? 'For enrolled students only, so it needs a place at a university.'
    : 'Open to fresh graduates like you.';
}

/** A posting as matching-service would score it: signals 0-100 blended by weights. */
/** The mock's version of matching's PostingBrief: the description's opening, cut at a word. */
function briefOf(description: string | null | undefined): string | null {
  const text = (description ?? '').replace(/\s+/g, ' ').trim();
  if (!text) return null;
  if (text.length <= 220) return text;
  const head = text.slice(0, 220);
  return `${head.slice(0, head.lastIndexOf(' '))}…`;
}

export function toMatch(p: MockPosting, feedback: Map<string, string>, cast: Student = TECH): MatchDetail {
  const ageMinutes = (Date.now() - new Date(p.firstSeenAt ?? Date.now()).getTime()) / MIN;
  const band = bandOf(p.fit, ageMinutes, p.deadline ?? null);
  const jitter = (k: number) =>
    Math.round(Math.max(5, Math.min(100, p.fit + Math.sin(k * 7.3 + p.fit) * 12)));
  const signals = { embedding: jitter(1), ranker: jitter(2), llm: jitter(3) };
  const weights = { embedding: 0.45, ranker: 0.3, llm: 0.25 };
  const fitScore = Math.round(
    signals.embedding * weights.embedding + signals.ranker * weights.ranker + signals.llm * weights.llm,
  );
  const track = cast.tracks[p.track];
  const kind = feedback.get(p.id);
  return {
    postingId: p.id,
    title: p.title,
    companyName: p.companyName,
    location: p.location,
    remotePolicy: p.remotePolicy,
    band,
    fitLevel: fitLevelOf(fitScore),
    fitScore,
    priority: fitScore * Math.exp(-ageMinutes / (60 * 24 * 3)),
    reason: p.reason,
    ageMinutes: Math.round(ageMinutes),
    deadline: p.deadline,
    trackId: trackId(p.track),
    feedback: (kind as MatchDetail['feedback']) ?? null,
    ...facetsOf(p),
    brief: briefOf(p.description),
    level: p.level,
    jobType: p.jobType,
    postedAt: p.postedAt,
    firstSeenAt: p.firstSeenAt,
    closed: false,
    eligible: true,
    ineligibleReason: null,
    scoredAt: iso(Math.min(ageMinutes, 30) * MIN),
    modelVersion: 'ranker-v3',
    explanation: {
      signals,
      weights,
      configuredWeights: weights,
      bestBullets: cast.bullets
        .filter(
          (b) =>
            (b.section === 'EXPERIENCE' || b.section === 'PROJECT') &&
            b.tags.some((t) => track?.keywords.includes(t)),
        )
        .sort((x, y) => y.priority - x.priority)
        .slice(0, 3)
        .map((b, i) => ({ bulletId: b.id, text: b.text, similarity: Math.max(0.4, p.fit / 100 - i * 0.07) })),
      reason: p.reason,
      trust: { score: p.trust.score },
      degraded: [],
    },
  };
}

/** Someone the demo can be seen as; each lives in students/. */
export const STUDENTS: Readonly<Record<CareerField, Student>> = { TECH, FINANCE, BUSINESS, MECHATRONICS };

export const trackId = (track: number) => mockId('trk', track + 1);

export function seedProfile(userId: string, onboarded: boolean, cast: Student = TECH): Profile {
  if (!onboarded) {
    // profile-service never returns a null header or preferences: a new user gets empty ones.
    return {
      userId,
      header: { links: [], education: [], languages: [], groups: [] },
      preferences: {
        roles: [],
        levels: [],
        cities: [],
        remote: [],
        jobTypes: [],
        maxPostingAgeDays: 21,
        excludeKeywords: [],
        timezone: null,
        dailyApplicationCap: 10,
        fields: ['TECH'],
        aiConsent: false,
        onboardingCompletedAt: null,
      },
      bullets: [],
      baseCvs: [],
      tracks: [],
      watchlist: [],
    };
  }
  const baseCvs = cast.tracks.map((track, i) => ({
    id: mockId('bcv', i + 1),
    name: track.cvName ?? track.name,
    trackId: trackId(i),
    bulletIds: [...(cast.baseCvBullets[i] ?? [])],
  }));
  return {
    userId,
    header: {
      fullName: cast.person.name,
      headline: cast.headline,
      email: cast.person.email,
      phone: null,
      location: 'Cairo, Egypt',
      links: [{ label: 'Portfolio', url: cast.person.site }],
      education: [
        {
          school: cast.person.school,
          degree: cast.degree,
          start: '2022',
          end: cast.graduates,
          details: null,
        },
      ],
      languages: ['Arabic (Native)', 'English (Fluent)', 'Spanish (Basic)'],
      groups: cast.groups.map((g) => ({ ...g })),
    },
    preferences: {
      roles: cast.tracks.map((track) => track.roles[0] ?? track.name),
      levels: ['INTERN', 'JUNIOR'],
      cities: ['Cairo', 'Giza', 'Alexandria'],
      remote: ['REMOTE', 'HYBRID', 'ONSITE'],
      aiConsent: true,
      jobTypes: ['FULL_TIME', 'INTERNSHIP', 'WORKING_STUDENT'],
      maxPostingAgeDays: 21,
      excludeKeywords: [...cast.excludeKeywords],
      timezone: 'Africa/Cairo',
      dailyApplicationCap: 10,
      fields: [cast.field],
      onboardingCompletedAt: iso(7 * 24 * 60 * MIN),
    },
    bullets: cast.bullets.map((b) => ({ ...b })),
    baseCvs,
    tracks: cast.tracks.map((track, i) => ({
      id: trackId(i),
      name: track.name,
      roles: [...track.roles],
      keywords: [...track.keywords],
      baseCvId: baseCvs[i]?.id ?? null,
      active: true,
    })),
    watchlist: [
      { id: mockId('wch', 1), companyName: cast.companies[3] ?? '', careersUrl: null, notes: null },
    ],
    updatedAt: iso(60 * MIN),
  };
}

export const seedSuggestions = (cast: Student = TECH): Suggestion[] =>
  cast.suggestions.map((s) => ({
    ...s,
    flags: [...s.flags],
    flagDetails: [...s.flagDetails],
    status: 'PENDING',
    createdBy: 'AGENT',
    createdAt: iso(3 * 60 * MIN),
  }));

export function seedApplications(postings: MockPosting[], cast: Student = TECH): Application[] {
  const statuses: Application['status'][] = [
    'PROPOSED',
    'PROPOSED',
    'PROPOSED',
    'PROPOSED',
    'APPROVED',
    'SENT',
    'SENT',
    'APPLIED_MANUALLY',
    'REPLIED',
    'INTERVIEW',
    'REJECTED',
    'GHOSTED',
    'SENT',
  ];
  return statuses.map((status, i) => {
    const p = postings[(i * 3 + 1) % postings.length]!;
    // Waiting items are hours old; sent ones spread over the last six weeks so the stats have a history.
    const created = i < 5 ? (i + 1) * 9 * 60 * MIN : ((i - 4) * 5 * 24 + 3) * 60 * MIN;
    // Alternate email and site applications so every path of the review queue shows up.
    const channel =
      i % 2 === 0 ? 'EMAIL' : p.applyChannel === 'EMAIL' || !p.applyChannel ? 'WEB' : p.applyChannel;
    const slug = (p.companyName ?? 'company').toLowerCase().replace(/[^a-z]+/g, '-');
    p.applyChannel = channel;
    p.applyEmail = channel === 'EMAIL' ? `careers@${slug}.example.com` : null;
    p.applyUrl =
      channel === 'EMAIL'
        ? null
        : (p.applyUrl ?? `https://careers.example.com/${slug}/${p.externalId ?? p.id}`);
    const sendState: Application['sendState'] =
      channel === 'EMAIL' && status === 'APPROVED'
        ? 'FAILED'
        : channel === 'EMAIL' && status !== 'PROPOSED'
          ? 'SENT'
          : null;
    return {
      id: mockId('app', i + 1),
      postingId: p.id,
      cvVersionId: i < 3 ? mockId('cv', i + 1) : null,
      channel,
      target: channel === 'EMAIL' ? p.applyEmail : p.applyUrl,
      applyUrl: channel === 'EMAIL' ? null : p.applyUrl,
      status,
      coverNote: status === 'PROPOSED' && i === 1 ? cast.tracks[p.track]?.coverNote : null,
      createdAt: iso(created),
      updatedAt: iso(created / 2),
      approvedAt: status === 'PROPOSED' ? null : iso(created - 60 * MIN),
      sentAt: ['SENT', 'REPLIED', 'INTERVIEW', 'REJECTED', 'GHOSTED'].includes(status)
        ? iso(created - 90 * MIN)
        : null,
      postingTitle: p.title,
      companyName: p.companyName,
      source: p.source,
      // application-service stores no fit score.
      fitScore: null,
      proposedBy: i === 1 ? 'AGENT' : i === 0 ? 'SYSTEM' : 'USER',
      notes: status === 'INTERVIEW' ? cast.interviewNote : null,
      interviewAt: status === 'INTERVIEW' ? inDays(2, 11) : null,
      sendState,
      lastSendError:
        sendState === 'FAILED'
          ? 'Gmail was not reachable, so nothing was sent. Retry when you are ready.'
          : null,
    };
  });
}

/** Sent applications with no answer for a while get a follow-up reminder. */
export function seedFollowUps(apps: Application[]): DueFollowUp[] {
  return apps
    .filter((a) => a.status === 'SENT' || a.status === 'APPLIED_MANUALLY')
    .map((a, i) => {
      const sent = a.sentAt ?? a.approvedAt ?? a.createdAt;
      const days = Math.max(1, Math.round((Date.now() - new Date(sent).getTime()) / (24 * 60 * MIN)));
      return {
        id: mockId('fup', i + 1),
        applicationId: a.id,
        postingId: a.postingId,
        postingTitle: a.postingTitle,
        companyName: a.companyName,
        status: a.status,
        sentAt: sent,
        dueAt: iso((days - 7) * 24 * 60 * MIN),
        daysSinceSent: days,
        ghostSuggested: days >= 21,
        suggestedStatus: days >= 21 ? 'GHOSTED' : null,
      };
    });
}

export function seedCvVersions(postings: MockPosting[], cast: Student = TECH): CvVersion[] {
  return [0, 1, 2].map((i) => {
    const p = postings[i]!;
    return {
      id: mockId('cv', i + 1),
      postingId: p.id,
      baseCvId: mockId('bcv', (p.track % 3) + 1),
      bulletIds: cast.baseCvBullets[p.track] ?? [],
      headline: null,
      atsScore: 72 + i * 6,
      matchedKeywords: [...(cast.tracks[p.track]?.keywords ?? [])].slice(0, 3),
      missingKeywords: [...(cast.tracks[p.track]?.missing ?? [])],
      pdfUrl: `/api/cv/${mockId('cv', i + 1)}/pdf`,
      pageCount: 1,
      status: 'READY',
      error: null,
      selectionMethod: 'EMBEDDING',
      trigger: 'USER',
      createdAt: iso((i + 1) * 25 * MIN),
      updatedAt: iso((i + 1) * 25 * MIN),
      postingTitle: p.title,
      companyName: p.companyName,
    };
  });
}

export function seedNotifications(postings: MockPosting[]): Notification[] {
  return [
    {
      id: mockId('ntf', 1),
      kind: 'APPLY_NOW',
      title: `Apply now: ${postings[0]!.title} at ${postings[0]!.companyName}`,
      body: 'Fit 91, posted 12 minutes ago. Your tailored CV is ready.',
      deepLink: `/postings/${postings[0]!.id}`,
      postingId: postings[0]!.id,
      sentAt: iso(10 * MIN),
      readAt: null,
    },
    {
      id: mockId('ntf', 2),
      kind: 'PROPOSED',
      title: 'The copilot proposed an application',
      body: `${postings[4]!.title} at ${postings[4]!.companyName}. Review it in the queue.`,
      deepLink: '/applications',
      postingId: null,
      sentAt: iso(95 * MIN),
      readAt: null,
    },
    {
      id: mockId('ntf', 3),
      kind: 'DIGEST',
      title: 'Warm matches: 6 new since this morning',
      body: null,
      deepLink: '/matches?band=GOOD',
      postingId: null,
      sentAt: iso(5 * 60 * MIN),
      readAt: iso(4 * 60 * MIN),
    },
    {
      id: mockId('ntf', 4),
      kind: 'FOLLOW_UP',
      title: 'Follow up with Corniche Commerce',
      body: 'No reply in 10 days. A short follow-up is a draft away.',
      deepLink: '/applications?tab=tracker',
      postingId: null,
      sentAt: iso(26 * 60 * MIN),
      readAt: iso(20 * 60 * MIN),
    },
  ];
}

export const seedChannels = (cast: Student = TECH): Channel[] => [
  {
    id: mockId('chn', 1),
    kind: 'NTFY',
    target: 'jobradar-demo-7f3a',
    enabled: true,
    disabledReason: null,
    createdAt: iso(7 * 24 * 60 * MIN),
  },
  {
    id: mockId('chn', 2),
    kind: 'EMAIL',
    target: cast.person.email,
    enabled: false,
    disabledReason: 'Turned off by you',
    createdAt: iso(7 * 24 * 60 * MIN),
  },
];

export const seedNotificationPrefs = (cast: Student = TECH): NotificationPrefs => ({
  quietHours: { start: '23:00', end: '07:30' },
  timezone: 'Africa/Cairo',
  applyNowMinFit: 85,
  dailyPushCap: 10,
  digestEnabled: true,
  digestTime: '08:00',
  channels: { NTFY: true, EMAIL: true },
  email: cast.person.email,
});

export function seedConversations(
  postings: MockPosting[],
  cast: Student = TECH,
): { summary: ConversationSummary; messages: AgentMessage[] }[] {
  const p = postings[1]!;
  return [
    {
      summary: {
        id: mockId('cnv', 1),
        title: cast.chat.question,
        mode: 'GENERAL',
        createdAt: iso(2 * 24 * 60 * MIN),
        updatedAt: iso(2 * 24 * 60 * MIN),
      },
      messages: [
        {
          id: mockId('msg', 1),
          role: 'user',
          content: cast.chat.question,
          toolCalls: [],
          toolResults: [],
          createdAt: iso(2 * 24 * 60 * MIN),
        },
        {
          id: mockId('msg', 2),
          role: 'assistant',
          content: `The strongest one is **${p.title}** at ${p.companyName}: ${cast.chat.because}. [Open it](/postings/${p.id}).`,
          toolCalls: [{ id: 'call-0', name: 'list_matches', arguments: { band: 'HOT', limit: 3 } }],
          toolResults: [
            {
              id: 'call-0',
              name: 'list_matches',
              ok: true,
              result: {
                items: [
                  {
                    postingId: p.id,
                    title: p.title,
                    companyName: p.companyName,
                    fitScore: p.fit,
                    ageMinutes: p.ageMinutes,
                  },
                ],
              },
              summary: '1 result',
            },
          ],
          createdAt: iso(2 * 24 * 60 * MIN - MIN),
        },
      ],
    },
  ];
}

/** llm-gateway's GET /v1/usage: one row per day, provider and purpose. */
export function seedUsage() {
  const r = rng(99);
  const purposes = [
    { purpose: 'rerank', provider: 'groq', share: 0.5 },
    { purpose: 'agent', provider: 'gemini', share: 0.25 },
    { purpose: 'tailor', provider: 'gemini', share: 0.15 },
    { purpose: 'embedding', provider: 'local', share: 0.1 },
  ];
  const rows = Array.from({ length: 30 }, (_, i) => {
    const day = new Date(Date.now() - (29 - i) * 24 * 60 * MIN).toISOString().slice(0, 10);
    const calls = Math.round(20 + r() * 60 + (i > 22 ? 40 : 0));
    return purposes.map(({ purpose, provider, share }) => {
      const c = Math.max(1, Math.round(calls * share));
      const inputTokens = c * Math.round(900 + r() * 600);
      const outputTokens = purpose === 'embedding' ? 0 : c * Math.round(150 + r() * 120);
      const costUsd =
        provider === 'local' ? 0 : Number((inputTokens * 0.00000015 + outputTokens * 0.0000006).toFixed(4));
      return { day, provider, purpose, calls: c, inputTokens, outputTokens, costUsd };
    });
  }).flat();
  const today = rows.filter((x) => x.day === rows[rows.length - 1]?.day);
  const sum = (xs: typeof rows, k: 'costUsd' | 'calls') => xs.reduce((s, x) => s + x[k], 0);
  return {
    from: rows[0]?.day ?? '',
    to: rows[rows.length - 1]?.day ?? '',
    rows,
    totalCostUsd: Number(sum(rows, 'costUsd').toFixed(4)),
    totalCalls: sum(rows, 'calls'),
    today: {
      globalUsd: Number((sum(today, 'costUsd') * 1.4).toFixed(4)),
      userUsd: Number(sum(today, 'costUsd').toFixed(4)),
      userCalls: sum(today, 'calls'),
    },
    limits: { globalDailyUsd: 2, userDailyUsd: 0.5, userDailyCalls: 400 },
  };
}

/** The server's seed sources (ingestion-service application.yml), each in a believable state. */
export function seedSources(): Source[] {
  const ago = (minutes: number) => new Date(Date.now() - minutes * 60_000).toISOString();
  const ahead = (minutes: number) => new Date(Date.now() + minutes * 60_000).toISOString();
  const run = (
    key: string,
    minutes: number,
    status: string,
    fetched: number,
    created: number,
    error?: string,
  ) => ({
    id: `run-${key}`,
    sourceKey: key,
    startedAt: ago(minutes + 1),
    finishedAt: ago(minutes),
    status,
    fetched,
    created,
    updated: Math.max(0, fetched - created),
    closed: 0,
    error: error ?? null,
  });
  const source = (
    key: string,
    type: string,
    schedule: string,
    health: string,
    lastRun: ReturnType<typeof run> | null,
    extra: Partial<Source> = {},
  ): Source => ({
    key,
    type,
    enabled: true,
    configured: true,
    schedule,
    rateLimitPerMinute: 4,
    lastRunAt: lastRun?.finishedAt ?? null,
    blockedUntil: null,
    lastRun,
    paused: false,
    health,
    companyName: null,
    tracked: false,
    contactEmails: [],
    ...extra,
  });
  return [
    source(
      'wuzzuf:egypt-tech',
      'public-board',
      'PT3H',
      'OK',
      run('wuzzuf:egypt-tech', 42, 'SUCCEEDED', 64, 9),
    ),
    source(
      'bayt:egypt-uae-tech',
      'public-board',
      'PT3H',
      'BLOCKED_BY_SITE',
      run('bayt:egypt-uae-tech', 95, 'BLOCKED', 0, 0, 'The site answered 403'),
      {
        blockedUntil: ahead(10 * 60),
      },
    ),
    source('remotive', 'remotive', 'PT1H', 'OK', run('remotive', 18, 'SUCCEEDED', 120, 4)),
    source(
      'greenhouse:careem',
      'greenhouse',
      'PT6H',
      'PARTIAL',
      run('greenhouse:careem', 130, 'PARTIAL', 31, 2, '2 job pages did not load'),
      { companyName: 'Careem' },
    ),
    source('lever:instabug', 'lever', 'PT6H', 'WAITING', null, { companyName: 'Instabug' }),
    source('jsearch:egypt-software', 'jsearch', 'P1D', 'NEEDS_SETUP', null, { configured: false }),
    source('breezy:maxab', 'breezy', 'PT1H', 'OFF', null, {
      enabled: false,
      companyName: 'MaxAB',
      offReason: 'closed',
    }),
  ];
}
