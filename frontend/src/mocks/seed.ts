import type { Application } from '@/api/applications';
import type { Band } from '@/api/common';
import type { Posting } from '@/api/ingestion';
import type { MatchDetail } from '@/api/matching';
import type { Channel, Notification, NotificationPrefs } from '@/api/notifications';
import type { Bullet, DraftBullet, Profile, Suggestion } from '@/api/profile';
import type { CvVersion } from '@/api/tailoring';
import type { AgentMessage, ConversationSummary } from '@/api/agent';
import { mockId, pick, rng } from './random';

/**
 * Sample data for mock mode: an invented student in Cairo, invented companies (generic names, no
 * real brands), and ~48 postings spread from minutes to three weeks old across three tracks.
 */

const MIN = 60_000;
const iso = (msAgo: number) => new Date(Date.now() - msAgo).toISOString();

export const TRACKS = [
  {
    id: mockId('trk', 1),
    name: 'Backend',
    roles: ['Backend Engineer', 'Java Developer'],
    keywords: ['java', 'spring', 'postgresql', 'kafka'],
  },
  {
    id: mockId('trk', 2),
    name: 'AI engineering',
    roles: ['AI Engineer', 'ML Engineer'],
    keywords: ['python', 'pytorch', 'llm', 'nlp'],
  },
  {
    id: mockId('trk', 3),
    name: 'Full-stack',
    roles: ['Full-stack Developer'],
    keywords: ['react', 'typescript', 'node'],
  },
] as const;

const COMPANIES = [
  'Nilewave Payments',
  'Delta Cloudworks',
  'Qasr Logistics Tech',
  'Sahel AI Labs',
  'Pharos Health Systems',
  'Corniche Commerce',
  'Mokattam Data',
  'Lotus Fintech',
  'Siwa Robotics',
  'Bahary Port Systems',
  'Zamalek Analytics',
  'Felucca Mobility',
  'Obelisk Security',
  'Papyrus Learning',
  'Khan Market Apps',
] as const;

const TITLES: Record<number, readonly string[]> = {
  0: [
    'Junior Backend Engineer',
    'Software Engineer Intern (Backend)',
    'Java Developer',
    'Graduate Backend Engineer',
    'Backend Engineer, Payments',
    'Platform Engineer Intern',
  ],
  1: [
    'AI Engineer Intern',
    'Junior Machine Learning Engineer',
    'NLP Engineer (Arabic)',
    'Computer Vision Engineer Intern',
    'LLM Application Engineer',
    'Data Scientist, Fresh Graduate',
  ],
  2: [
    'Junior Full-stack Developer',
    'Frontend Engineer (React)',
    'Full-stack Engineer Intern',
    'Software Engineer, Web Platform',
  ],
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
  remotive: 'LINK',
  'gmail-alert': 'LINKEDIN_ALERT',
};

const REASONS = [
  'Spring Boot and PostgreSQL match your train-booking API bullets; junior level and hybrid in Cairo fit your preferences.',
  'Strong overlap with your PyTorch and transfer-learning projects; the internship timing fits your graduation date.',
  'React and TypeScript match your web projects, but the posting asks for two years of experience.',
  'Kafka and microservices appear in your JobRadar project bullets; posted minutes ago.',
  'Computer vision role close to your CNN coursework; on-site in Alexandria is outside your main city.',
  'Arabic NLP is a new area for your CV, but your LSTM project is a reasonable bridge.',
  'REST API design and testing match your internship bullets; remote from Egypt is allowed.',
];

function description(title: string, company: string, track: number): string {
  const stack = [
    'Java 21, Spring Boot, PostgreSQL, Kafka and Docker',
    'Python, PyTorch, Hugging Face and a vector database',
    'React, TypeScript, Node.js and PostgreSQL',
  ][track];
  return [
    `${company} is hiring a ${title} to join a small product team in Egypt.`,
    '',
    'What you will do',
    '- Build and ship features end to end with a senior engineer reviewing your work',
    '- Write tests and take part in code review',
    '- Help improve monitoring and the deployment pipeline',
    '',
    'What we look for',
    `- Solid fundamentals and hands-on projects with ${stack}`,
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

function bandOf(fit: number, ageMinutes: number, deadline: string | null): Band {
  if (deadline && new Date(deadline).getTime() - Date.now() < 5 * 24 * 60 * MIN) return 'DEADLINE';
  if (fit >= 75 && ageMinutes <= 240) return 'HOT';
  if (fit >= 60 && ageMinutes <= 4 * 24 * 60) return 'WARM';
  return 'BACKLOG';
}

export function seedPostings(): MockPosting[] {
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
    const company = pick(r, COMPANIES);
    const title = pick(r, TITLES[track] ?? []);
    const loc = pick(r, LOCATIONS);
    const source = pick(r, SOURCES);
    const flags: string[] = [];
    if (r() < 0.08) flags.push('RELOCATION_REQUIRED');
    if (r() < 0.06) flags.push('VAGUE_DESCRIPTION');
    if (r() < 0.04) flags.push('PERSONAL_EMAIL');
    const deadline =
      i % 11 === 5 ? new Date(Date.now() + (2 + (i % 3)) * 24 * 60 * MIN).toISOString().slice(0, 10) : null;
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
      description: description(title, company, track),
      applyUrl: `https://careers.example.com/${company.toLowerCase().replace(/[^a-z]+/g, '-')}/${10000 + i}`,
      applyChannel: CHANNEL_BY_SOURCE[source] ?? 'LINK',
      applyEmail: null,
      postedAt: iso(ageMinutes * MIN + 20 * MIN),
      firstSeenAt: iso(ageMinutes * MIN),
      closedAt: null,
      deadline,
      trust: { score: flags.length ? 0.55 : 0.9 + r() * 0.1, flags },
      track,
      fit,
      ageMinutes,
      reason: pick(r, REASONS),
    });
  }
  return out;
}

export function toMatch(p: MockPosting, saved: Set<string>, cvReady: Set<string>): MatchDetail {
  const ageMinutes = (Date.now() - new Date(p.firstSeenAt).getTime()) / MIN;
  const band = bandOf(p.fit, ageMinutes, p.deadline ?? null);
  const f = p.fit / 100;
  const jitter = (k: number) => Math.max(0.05, Math.min(1, f + Math.sin(k * 7.3 + p.fit) * 0.12));
  const signals = [
    { key: 'embedding', label: 'CV similarity', value: jitter(1), weight: 0.35 },
    { key: 'ranker', label: 'Learned ranker', value: jitter(2), weight: 0.25 },
    { key: 'llm', label: 'AI rerank', value: jitter(3), weight: 0.2 },
    { key: 'title', label: 'Title matches a role', value: p.track === 2 ? 0.6 : 0.9, weight: 0.1 },
    {
      key: 'location',
      label: 'Location fits',
      value: p.remotePolicy === 'REMOTE' || p.location?.includes('Cairo') ? 1 : 0.5,
      weight: 0.1,
    },
  ];
  const fitScore = Math.round(signals.reduce((s, x) => s + x.value * x.weight, 0) * 100);
  const track = TRACKS[p.track];
  return {
    postingId: p.id,
    title: p.title,
    companyName: p.companyName,
    location: p.location,
    remotePolicy: p.remotePolicy,
    band,
    fitScore,
    priority: fitScore * Math.exp(-ageMinutes / (60 * 24 * 3)),
    reason: p.reason,
    ageMinutes,
    trackId: track?.id ?? null,
    applyChannel: p.applyChannel,
    trust: p.trust,
    saved: saved.has(p.id),
    cvReady: cvReady.has(p.id),
    eligible: true,
    ineligibleReason: null,
    embeddingFit: signals[0]?.value ?? null,
    rankerScore: signals[1]?.value ?? null,
    llmFit: signals[2]?.value ?? null,
    explanation: {
      signals,
      bestBullets: SEED_BULLETS.filter((b) => b.section === 'EXPERIENCE' || b.section === 'PROJECTS')
        .slice(p.track * 2, p.track * 2 + 3)
        .map((b, i) => ({ bulletId: b.id, text: b.text, similarity: Math.max(0.4, f - i * 0.07) })),
      matchedKeywords: [...(track?.keywords ?? [])].slice(0, 3),
      missingKeywords:
        p.track === 0
          ? ['kubernetes', 'grpc']
          : p.track === 1
            ? ['mlops', 'airflow']
            : ['next.js', 'graphql'],
    },
  };
}

export const SEED_BULLETS: Bullet[] = [
  {
    id: 'exp-telco-api-1',
    section: 'EXPERIENCE',
    group: 'Telecom operator, Backend intern',
    text: 'Built REST endpoints in Spring Boot for a train-ticket booking feature, with integration tests on PostgreSQL in Testcontainers.',
    tags: ['java', 'spring'],
    skills: ['Java', 'Spring Boot', 'PostgreSQL'],
    metrics: [],
    priority: 5,
    archived: false,
  },
  {
    id: 'exp-telco-api-2',
    section: 'EXPERIENCE',
    group: 'Telecom operator, Backend intern',
    text: 'Cut a slow seat-availability query from 1.2 s to 180 ms by adding a composite index and rewriting a join.',
    tags: ['sql'],
    skills: ['PostgreSQL'],
    metrics: ['1.2 s', '180 ms'],
    priority: 4,
    archived: false,
  },
  {
    id: 'proj-jobradar-1',
    section: 'PROJECTS',
    group: 'JobRadar, job-search copilot',
    text: 'Designed an event-driven system of Spring Boot services on Kafka with a transactional outbox and per-service PostgreSQL.',
    tags: ['kafka', 'java'],
    skills: ['Kafka', 'Spring Boot'],
    metrics: [],
    priority: 5,
    archived: false,
  },
  {
    id: 'proj-jobradar-2',
    section: 'PROJECTS',
    group: 'JobRadar, job-search copilot',
    text: 'Wrote an LLM gateway with provider fallback, per-user budgets and a usage ledger.',
    tags: ['llm'],
    skills: ['Java', 'LLMs'],
    metrics: [],
    priority: 4,
    archived: false,
  },
  {
    id: 'proj-video-1',
    section: 'PROJECTS',
    group: 'Deep video summarisation, course project',
    text: 'Trained a CNN-LSTM model in PyTorch to pick keyframes, using transfer learning from an ImageNet backbone.',
    tags: ['pytorch'],
    skills: ['PyTorch', 'Python'],
    metrics: [],
    priority: 4,
    archived: false,
  },
  {
    id: 'proj-f1-1',
    section: 'PROJECTS',
    group: 'F1 podium prediction, course project',
    text: 'Built a podium classifier on historic race data with pandas and scikit-learn, reaching 0.81 F1 on held-out seasons.',
    tags: ['python', 'ml'],
    skills: ['Python', 'scikit-learn'],
    metrics: ['0.81'],
    priority: 3,
    archived: false,
  },
  {
    id: 'proj-synapse-1',
    section: 'PROJECTS',
    group: 'Exam assessment web app, team project',
    text: 'Built student, teacher and parent views in Next.js and Tailwind, with role-based routing.',
    tags: ['react'],
    skills: ['Next.js', 'TypeScript'],
    metrics: [],
    priority: 3,
    archived: false,
  },
  {
    id: 'proj-fitness-1',
    section: 'PROJECTS',
    group: 'Diet and workout tracker',
    text: 'Shipped a MERN app for logging meals and workouts, with weekly progress charts.',
    tags: ['react', 'node'],
    skills: ['React', 'Node.js', 'MongoDB'],
    metrics: [],
    priority: 2,
    archived: false,
  },
  {
    id: 'edu-1',
    section: 'EDUCATION',
    group: 'Computer Engineering, Digital Media',
    text: 'Relevant courses: Computer Vision, Machine Learning, Advanced Video Processing, Human-Computer Interaction.',
    tags: [],
    skills: [],
    metrics: [],
    priority: 2,
    archived: false,
  },
  {
    id: 'skills-1',
    section: 'SKILLS',
    group: null,
    text: 'Java, Python, TypeScript, C/C++; Spring Boot, React, PyTorch; PostgreSQL, Kafka, Docker.',
    tags: [],
    skills: [],
    metrics: [],
    priority: 1,
    archived: false,
  },
  {
    id: 'act-1',
    section: 'ACTIVITIES',
    group: 'Student society',
    text: 'Ran two hands-on Git and GitHub workshops for first-year students.',
    tags: [],
    skills: [],
    metrics: [],
    priority: 1,
    archived: false,
  },
];

export function seedProfile(userId: string, onboarded: boolean): Profile {
  const backendCv = {
    id: mockId('bcv', 1),
    name: 'Backend',
    trackId: TRACKS[0].id,
    bulletIds: SEED_BULLETS.filter((b) => !b.id.startsWith('proj-video')).map((b) => b.id),
  };
  const aiCv = {
    id: mockId('bcv', 2),
    name: 'AI and ML',
    trackId: TRACKS[1].id,
    bulletIds: SEED_BULLETS.filter((b) => !b.id.startsWith('exp-telco-api-2')).map((b) => b.id),
  };
  const webCv = {
    id: mockId('bcv', 3),
    name: 'Full-stack',
    trackId: TRACKS[2].id,
    bulletIds: SEED_BULLETS.map((b) => b.id),
  };
  if (!onboarded) {
    return {
      userId,
      header: null,
      preferences: null,
      bullets: [],
      baseCvs: [],
      tracks: [],
      watchlist: [],
      onboardedAt: null,
    };
  }
  return {
    userId,
    header: {
      fullName: 'Demo Student',
      headline: 'Computer engineering student, backend and AI',
      email: 'demo@example.com',
      phone: null,
      location: 'Cairo, Egypt',
      links: [{ label: 'Portfolio', url: 'https://example.com' }],
      education: [
        {
          school: 'A university in Cairo',
          degree: 'BSc Computer Engineering',
          start: '2022',
          end: '2027',
          details: null,
        },
      ],
      languages: ['Arabic (native)', 'English (fluent)', 'German (basic)'],
    },
    preferences: {
      roles: ['Backend Engineer', 'AI Engineer', 'Full-stack Developer'],
      levels: ['INTERN', 'JUNIOR'],
      cities: ['Cairo', 'Giza', 'Alexandria'],
      remote: ['REMOTE', 'HYBRID', 'ONSITE'],
      jobTypes: ['FULL_TIME', 'INTERNSHIP'],
      maxPostingAgeDays: 21,
      excludeKeywords: ['senior', 'lead', 'sales'],
      timezone: 'Africa/Cairo',
      dailyApplicationCap: 10,
    },
    bullets: SEED_BULLETS.map((b) => ({ ...b })),
    baseCvs: [backendCv, aiCv, webCv],
    tracks: [
      {
        ...TRACKS[0],
        roles: [...TRACKS[0].roles],
        keywords: [...TRACKS[0].keywords],
        baseCvId: backendCv.id,
      },
      { ...TRACKS[1], roles: [...TRACKS[1].roles], keywords: [...TRACKS[1].keywords], baseCvId: aiCv.id },
      { ...TRACKS[2], roles: [...TRACKS[2].roles], keywords: [...TRACKS[2].keywords], baseCvId: webCv.id },
    ],
    watchlist: [{ companyName: 'Sahel AI Labs', careersUrl: null }],
    onboardedAt: iso(7 * 24 * 60 * MIN),
  };
}

export const PDF_DRAFTS: DraftBullet[] = [
  {
    id: 'draft-1',
    section: 'EXPERIENCE',
    group: 'Telecom operator, Backend intern',
    text: 'Built REST endpoints in Spring Boot for a train ticket booking feature.',
    source: 'CV_PDF',
    confidence: 0.92,
  },
  {
    id: 'draft-2',
    section: 'EXPERIENCE',
    group: 'Telecom operator, Backend intern',
    text: 'Improved a seat availability query from 1.2s to 180ms with a composite index.',
    source: 'CV_PDF',
    confidence: 0.88,
  },
  {
    id: 'draft-3',
    section: 'PROJECTS',
    group: 'Deep video summarisation',
    text: 'Trained a CNN-LSTM keyframe model in PyTorch with transfer learning.',
    source: 'CV_PDF',
    confidence: 0.9,
  },
  {
    id: 'draft-4',
    section: 'SKILLS',
    group: null,
    text: 'Java, Python, TypeScript, Spring Boot, React, PyTorch, PostgreSQL, Docker',
    source: 'CV_PDF',
    confidence: 0.97,
  },
];

export const SEED_SUGGESTIONS: Suggestion[] = [
  {
    id: 'sug-1',
    bulletId: 'exp-telco-api-1',
    before:
      'Built REST endpoints in Spring Boot for a train-ticket booking feature, with integration tests on PostgreSQL in Testcontainers.',
    after:
      'Built and tested REST endpoints in Spring Boot for train-ticket booking, with PostgreSQL integration tests in Testcontainers.',
    rationale: 'Shorter, and leads with the verb pair recruiters scan for.',
    flags: [],
  },
  {
    id: 'sug-2',
    bulletId: 'proj-jobradar-1',
    before:
      'Designed an event-driven system of Spring Boot services on Kafka with a transactional outbox and per-service PostgreSQL.',
    after:
      'Designed an event-driven system of 10 Spring Boot services on Kafka and Kubernetes, with a transactional outbox and per-service PostgreSQL.',
    rationale: 'Adds scale and deployment context, which backend postings ask for.',
    flags: [
      { kind: 'NEW_NUMBER', value: '10' },
      { kind: 'NEW_SKILL', value: 'Kubernetes' },
    ],
  },
  {
    id: 'sug-3',
    bulletId: 'proj-video-1',
    before:
      'Trained a CNN-LSTM model in PyTorch to pick keyframes, using transfer learning from an ImageNet backbone.',
    after:
      'Trained a CNN-LSTM keyframe model in PyTorch with transfer learning from an ImageNet backbone, improving F-score by 12%.',
    rationale: 'A measured result makes the project concrete.',
    flags: [{ kind: 'NEW_NUMBER', value: '12%' }],
  },
];

export function seedApplications(postings: MockPosting[]): Application[] {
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
    const created = (i + 1) * 9 * 60 * MIN;
    return {
      id: mockId('app', i + 1),
      postingId: p.id,
      cvVersionId: i < 3 ? mockId('cv', i + 1) : null,
      channel: p.applyChannel,
      target: p.applyUrl,
      status,
      coverNote:
        status === 'PROPOSED' && i === 1
          ? 'Your Kafka project is the closest match; the role is hybrid in Cairo.'
          : null,
      createdAt: iso(created),
      updatedAt: iso(created / 2),
      approvedAt: status === 'PROPOSED' ? null : iso(created - 60 * MIN),
      sentAt: ['SENT', 'REPLIED', 'INTERVIEW', 'REJECTED', 'GHOSTED'].includes(status)
        ? iso(created - 90 * MIN)
        : null,
      postingTitle: p.title,
      companyName: p.companyName,
      fitScore: p.fit,
      proposedBy: i === 1 ? 'AGENT' : i === 0 ? 'SYSTEM' : 'USER',
    };
  });
}

export function seedCvVersions(postings: MockPosting[]): CvVersion[] {
  return [0, 1, 2].map((i) => {
    const p = postings[i]!;
    return {
      id: mockId('cv', i + 1),
      postingId: p.id,
      baseCvId: mockId('bcv', (p.track % 3) + 1),
      bulletIds: SEED_BULLETS.slice(0, 7).map((b) => b.id),
      atsScore: 72 + i * 6,
      pdfUrl: null,
      status: 'READY',
      createdAt: iso((i + 1) * 25 * MIN),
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
      deepLink: '/matches?band=WARM',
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

export const SEED_CHANNELS: Channel[] = [
  { id: mockId('chn', 1), kind: 'NTFY', target: 'jobradar-demo-7f3a', enabled: true },
  { id: mockId('chn', 2), kind: 'EMAIL', target: 'demo@example.com', enabled: false },
];

export const SEED_NOTIFICATION_PREFS: NotificationPrefs = {
  quietHours: { start: '23:00', end: '07:30' },
  timezone: 'Africa/Cairo',
  applyNowMinFit: 85,
};

export function seedConversations(
  postings: MockPosting[],
): { summary: ConversationSummary; messages: AgentMessage[] }[] {
  const p = postings[1]!;
  return [
    {
      summary: {
        id: mockId('cnv', 1),
        title: 'Which hot postings fit my backend track?',
        mode: 'DEFAULT',
        createdAt: iso(2 * 24 * 60 * MIN),
        updatedAt: iso(2 * 24 * 60 * MIN),
      },
      messages: [
        {
          id: mockId('msg', 1),
          role: 'user',
          content: 'Which hot postings fit my backend track?',
          toolCalls: [],
          toolResults: [],
          createdAt: iso(2 * 24 * 60 * MIN),
        },
        {
          id: mockId('msg', 2),
          role: 'assistant',
          content: `The strongest one is **${p.title}** at ${p.companyName}: your Spring Boot booking API and the Kafka project line up with its stack. [Open it](/postings/${p.id}).`,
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

export function seedUsage() {
  const r = rng(99);
  const days = Array.from({ length: 30 }, (_, i) => {
    const date = new Date(Date.now() - (29 - i) * 24 * 60 * MIN).toISOString().slice(0, 10);
    const calls = Math.round(20 + r() * 60 + (i > 22 ? 40 : 0));
    const inputTokens = calls * Math.round(900 + r() * 600);
    const outputTokens = calls * Math.round(150 + r() * 120);
    return {
      date,
      calls,
      inputTokens,
      outputTokens,
      costUsd: Number((inputTokens * 0.00000015 + outputTokens * 0.0000006).toFixed(4)),
    };
  });
  return {
    days,
    byPurpose: [
      { purpose: 'rerank', calls: 1120, costUsd: 0.21 },
      { purpose: 'agent', calls: 310, costUsd: 0.38 },
      { purpose: 'tailor', calls: 95, costUsd: 0.06 },
      { purpose: 'embedding', calls: 640, costUsd: 0.0 },
    ],
    budget: { dailyUsd: 0.5, dailyCalls: 400, usedTodayUsd: 0.07, usedTodayCalls: days[29]?.calls ?? 0 },
  };
}
