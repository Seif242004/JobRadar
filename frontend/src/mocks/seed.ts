import type { Source } from '@/api/ingestion';
import type { Application, DueFollowUp } from '@/api/applications';
import { fitLevelOf, type MatchBand } from '@/api/common';
import type { Posting } from '@/api/ingestion';
import type { MatchDetail } from '@/api/matching';
import type { Channel, Notification, NotificationPrefs } from '@/api/notifications';
import type { Bullet, Profile, Suggestion } from '@/api/profile';
import type { CvVersion } from '@/api/tailoring';
import type { AgentMessage, ConversationSummary } from '@/api/agent';
import { facetsOf } from './facets';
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
  remotive: 'WEB',
  'gmail-alert': 'EMAIL',
};

/** Why a posting fits, by track, so the reason always talks about the right kind of job. */
const REASONS: Record<number, readonly string[]> = {
  0: [
    'Spring Boot and PostgreSQL match your train-booking API bullets.',
    'Kafka and microservices appear in your JobRadar project bullets.',
    'REST API design and testing match your internship bullets.',
  ],
  1: [
    'Strong overlap with your PyTorch and transfer-learning projects.',
    'Close to your CNN coursework and the image classifier you built.',
    'Your LSTM and retrieval projects cover most of what the team asks for.',
  ],
  2: [
    'React and TypeScript match your web projects.',
    'Your full-stack booking app covers the React and Node.js side of this role.',
    'The stack matches your Spring Boot and React projects.',
  ],
};

/** The second half of a reason: what the place and fit mean for this student. */
function placeNote(location: string, remote: string, fit: number): string {
  if (remote === 'REMOTE') return 'Remote from Egypt is allowed.';
  if (location.startsWith('Alexandria')) return 'It is on-site in Alexandria, outside your main city.';
  if (fit < 60) return 'It asks for more experience than your CV shows.';
  return remote === 'HYBRID' ? 'Hybrid in greater Cairo fits your preferences.' : 'On-site in greater Cairo.';
}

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

function bandOf(fit: number, ageMinutes: number, deadline: string | null): MatchBand {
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
      description: description(title, company, track),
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
      reason: `${pick(r, REASONS[track] ?? REASONS[0] ?? [])} ${placeNote(loc.location, loc.remote, fit)}`,
    });
  }
  out.push(...studentPostings(out.length));
  return out;
}

/**
 * Hand-written postings that cover the student filters (working student, internships, graduate
 * programmes, part-time) and a few countries and levels the random ones never reach.
 */
function studentPostings(start: number): MockPosting[] {
  const day = 24 * 60;
  const rows: {
    title: string;
    company: string;
    location: string;
    remote: string;
    age: number;
    fit: number;
    track: number;
    body: string;
    deadlineDays?: number;
    email?: string;
  }[] = [
    {
      title: 'Working Student, Backend (Java)',
      company: 'Delta Cloudworks',
      location: 'Berlin, Germany',
      remote: 'HYBRID',
      age: 45,
      fit: 88,
      track: 0,
      body: 'Werkstudent role for 16 to 20 hours a week next to your studies. Java, Spring Boot and PostgreSQL. You must be enrolled at a university for the whole contract. Pay: €16 per hour.',
    },
    {
      title: 'Software Engineering Intern, Summer 2027',
      company: 'Nilewave Payments',
      location: 'Cairo, Egypt',
      remote: 'HYBRID',
      age: 95,
      fit: 85,
      track: 0,
      body: 'Ten-week paid internship for final-year students. Build payment APIs with Java and Kafka with a mentor. Stipend: EGP 9,000 per month.',
      email: 'internships@nilewave-payments.example.com',
    },
    {
      title: 'Part-time Frontend Developer (Students)',
      company: 'Papyrus Learning',
      location: 'Remote (EMEA)',
      remote: 'REMOTE',
      age: 210,
      fit: 78,
      track: 2,
      body: 'Twenty hours a week, built for students. React and TypeScript on our course player. Flexible hours around exams.',
    },
    {
      title: 'Graduate Programme, Software Engineering',
      company: 'Corniche Commerce',
      location: 'Dubai, United Arab Emirates',
      remote: 'ONSITE',
      age: 620,
      fit: 73,
      track: 0,
      body: 'Two-year rotational programme. Open to final-year students graduating by summer 2027 and to graduates from the last year.',
    },
    {
      title: 'Werkstudent Data Engineering',
      company: 'Mokattam Data',
      location: 'Munich, Germany',
      remote: 'HYBRID',
      age: 1500,
      fit: 71,
      track: 1,
      body: 'Working student in our data platform team. Python, SQL and Airflow. Up to 20 hours a week during the semester.',
    },
    {
      title: 'Machine Learning Intern',
      company: 'Sahel AI Labs',
      location: 'Amsterdam, Netherlands',
      remote: 'HYBRID',
      age: 2600,
      fit: 67,
      track: 1,
      body: 'Six-month internship for master or senior bachelor students. PyTorch, model evaluation and a research paper reading group.',
    },
    {
      title: 'Cloud Security Intern',
      company: 'Obelisk Security',
      location: 'Alexandria, Egypt',
      remote: 'ONSITE',
      age: 3200,
      fit: 64,
      track: 0,
      body: 'Summer training for students in computer engineering. Linux, networking basics and cloud security tools.',
      deadlineDays: 3,
      email: 'careers@obelisk-security.example.com',
    },
    {
      title: 'Senior Backend Engineer',
      company: 'Lotus Fintech',
      location: 'Riyadh, Saudi Arabia',
      remote: 'ONSITE',
      age: 3000,
      fit: 52,
      track: 0,
      body: 'Six years of experience with Java microservices. Salary: SAR 28,000 per month plus housing.',
    },
    {
      title: 'Mid-level QA Engineer',
      company: 'Felucca Mobility',
      location: 'Cairo, Egypt',
      remote: 'ONSITE',
      age: 5200,
      fit: 47,
      track: 0,
      body: 'Three years of test automation with Selenium or Playwright. You will own the regression suite.',
    },
  ];
  return rows.map((row, k): MockPosting => {
    const i = start + k;
    const slug = row.company.toLowerCase().replace(/[^a-z]+/g, '-');
    const intern = /intern|student|werkstudent/i.test(row.title);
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
      reason: intern
        ? 'Open to students like you, and the stack matches your Spring Boot and React projects.'
        : 'Asks for more experience than your CV shows, kept here in case you want it.',
    };
  });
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

export function toMatch(p: MockPosting, feedback: Map<string, string>): MatchDetail {
  const ageMinutes = (Date.now() - new Date(p.firstSeenAt ?? Date.now()).getTime()) / MIN;
  const band = bandOf(p.fit, ageMinutes, p.deadline ?? null);
  const jitter = (k: number) =>
    Math.round(Math.max(5, Math.min(100, p.fit + Math.sin(k * 7.3 + p.fit) * 12)));
  const signals = { embedding: jitter(1), ranker: jitter(2), llm: jitter(3) };
  const weights = { embedding: 0.45, ranker: 0.3, llm: 0.25 };
  const fitScore = Math.round(
    signals.embedding * weights.embedding + signals.ranker * weights.ranker + signals.llm * weights.llm,
  );
  const track = TRACKS[p.track];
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
    trackId: track?.id ?? null,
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
      bestBullets: SEED_BULLETS.filter((b) => b.section === 'EXPERIENCE' || b.section === 'PROJECT')
        .slice(p.track * 2, p.track * 2 + 3)
        .map((b, i) => ({ bulletId: b.id, text: b.text, similarity: Math.max(0.4, p.fit / 100 - i * 0.07) })),
      reason: p.reason,
      trust: { score: p.trust.score },
      degraded: [],
    },
  };
}

export const SEED_BULLETS: Bullet[] = (
  [
    {
      id: 'exp-telco-api-1',
      section: 'EXPERIENCE',
      group: 'Telecom operator, Backend intern',
      text: 'Built REST endpoints in Spring Boot for a train-ticket booking feature, with integration tests on PostgreSQL in Testcontainers.',
      tags: ['java', 'spring'],
      skills: ['Java', 'Spring Boot', 'PostgreSQL'],
      metrics: [],
      priority: 5,
      status: 'ACTIVE',
      source: 'SEED_IMPORT',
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
      status: 'ACTIVE',
      source: 'SEED_IMPORT',
    },
    {
      id: 'proj-jobradar-1',
      section: 'PROJECT',
      group: 'JobRadar, job-search copilot',
      text: 'Designed an event-driven system of Spring Boot services on Kafka with a transactional outbox and per-service PostgreSQL.',
      tags: ['kafka', 'java'],
      skills: ['Kafka', 'Spring Boot'],
      metrics: [],
      priority: 5,
      status: 'ACTIVE',
      source: 'SEED_IMPORT',
    },
    {
      id: 'proj-jobradar-2',
      section: 'PROJECT',
      group: 'JobRadar, job-search copilot',
      text: 'Wrote an LLM gateway with provider fallback, per-user budgets and a usage ledger.',
      tags: ['llm'],
      skills: ['Java', 'LLMs'],
      metrics: [],
      priority: 4,
      status: 'ACTIVE',
      source: 'SEED_IMPORT',
    },
    {
      id: 'proj-video-1',
      section: 'PROJECT',
      group: 'Deep video summarisation, course project',
      text: 'Trained a CNN-LSTM model in PyTorch to pick keyframes, using transfer learning from an ImageNet backbone.',
      tags: ['pytorch'],
      skills: ['PyTorch', 'Python'],
      metrics: [],
      priority: 4,
      status: 'ACTIVE',
      source: 'SEED_IMPORT',
    },
    {
      id: 'proj-f1-1',
      section: 'PROJECT',
      group: 'F1 podium prediction, course project',
      text: 'Built a podium classifier on historic race data with pandas and scikit-learn, reaching 0.81 F1 on held-out seasons.',
      tags: ['python', 'ml'],
      skills: ['Python', 'scikit-learn'],
      metrics: ['0.81'],
      priority: 3,
      status: 'ACTIVE',
      source: 'SEED_IMPORT',
    },
    {
      id: 'proj-synapse-1',
      section: 'PROJECT',
      group: 'Exam assessment web app, team project',
      text: 'Built student, teacher and parent views in Next.js and Tailwind, with role-based routing.',
      tags: ['react'],
      skills: ['Next.js', 'TypeScript'],
      metrics: [],
      priority: 3,
      status: 'ACTIVE',
      source: 'SEED_IMPORT',
    },
    {
      id: 'proj-fitness-1',
      section: 'PROJECT',
      group: 'Diet and workout tracker',
      text: 'Shipped a MERN app for logging meals and workouts, with weekly progress charts.',
      tags: ['react', 'node'],
      skills: ['React', 'Node.js', 'MongoDB'],
      metrics: [],
      priority: 2,
      status: 'ACTIVE',
      source: 'SEED_IMPORT',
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
      status: 'ACTIVE',
      source: 'SEED_IMPORT',
    },
    {
      id: 'skills-1',
      section: 'SKILL',
      group: null,
      text: 'Java, Python, TypeScript, C/C++; Spring Boot, React, PyTorch; PostgreSQL, Kafka, Docker.',
      tags: [],
      skills: [],
      metrics: [],
      priority: 1,
      status: 'ACTIVE',
      source: 'SEED_IMPORT',
    },
    {
      id: 'act-1',
      section: 'OTHER',
      group: 'Student society',
      text: 'Ran two hands-on Git and GitHub workshops for first-year students.',
      tags: [],
      skills: [],
      metrics: [],
      priority: 1,
      status: 'ACTIVE',
      source: 'SEED_IMPORT',
    },
  ] as Omit<Bullet, 'position'>[]
).map((b, i) => ({ ...b, position: i }));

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
        onboardingCompletedAt: null,
      },
      bullets: [],
      baseCvs: [],
      tracks: [],
      watchlist: [],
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
      groups: [
        { name: 'Telecom operator, Backend intern', dates: 'Jul 2025 to Sep 2025', subtitle: 'Cairo' },
      ],
    },
    preferences: {
      roles: ['Backend Engineer', 'AI Engineer', 'Full-stack Developer'],
      levels: ['INTERN', 'JUNIOR'],
      cities: ['Cairo', 'Giza', 'Alexandria'],
      remote: ['REMOTE', 'HYBRID', 'ONSITE'],
      jobTypes: ['FULL_TIME', 'INTERNSHIP', 'WORKING_STUDENT'],
      maxPostingAgeDays: 21,
      excludeKeywords: ['senior', 'lead', 'sales'],
      timezone: 'Africa/Cairo',
      dailyApplicationCap: 10,
      onboardingCompletedAt: iso(7 * 24 * 60 * MIN),
    },
    bullets: SEED_BULLETS.map((b) => ({ ...b })),
    baseCvs: [backendCv, aiCv, webCv],
    tracks: [
      {
        ...TRACKS[0],
        roles: [...TRACKS[0].roles],
        keywords: [...TRACKS[0].keywords],
        baseCvId: backendCv.id,
        active: true,
      },
      {
        ...TRACKS[1],
        roles: [...TRACKS[1].roles],
        keywords: [...TRACKS[1].keywords],
        baseCvId: aiCv.id,
        active: true,
      },
      {
        ...TRACKS[2],
        roles: [...TRACKS[2].roles],
        keywords: [...TRACKS[2].keywords],
        baseCvId: webCv.id,
        active: true,
      },
    ],
    watchlist: [{ id: mockId('wch', 1), companyName: 'Sahel AI Labs', careersUrl: null, notes: null }],
    updatedAt: iso(60 * MIN),
  };
}

/** What a CV PDF import adds: DRAFT bullets the user confirms or discards. */
export const PDF_DRAFTS: Omit<Bullet, 'id' | 'position'>[] = [
  {
    section: 'EXPERIENCE',
    group: 'Telecom operator, Backend intern',
    text: 'Built REST endpoints in Spring Boot for a train ticket booking feature.',
    tags: [],
    skills: ['Spring Boot'],
    metrics: [],
    priority: 3,
    status: 'DRAFT',
    source: 'PDF_IMPORT',
  },
  {
    section: 'EXPERIENCE',
    group: 'Telecom operator, Backend intern',
    text: 'Improved a seat availability query from 1.2s to 180ms with a composite index.',
    tags: [],
    skills: ['PostgreSQL'],
    metrics: ['1.2s', '180ms'],
    priority: 3,
    status: 'DRAFT',
    source: 'PDF_IMPORT',
  },
  {
    section: 'PROJECT',
    group: 'Deep video summarisation',
    text: 'Trained a CNN-LSTM keyframe model in PyTorch with transfer learning.',
    tags: [],
    skills: ['PyTorch'],
    metrics: [],
    priority: 3,
    status: 'DRAFT',
    source: 'PDF_IMPORT',
  },
  {
    section: 'SKILL',
    group: null,
    text: 'Java, Python, TypeScript, Spring Boot, React, PyTorch, PostgreSQL, Docker',
    tags: [],
    skills: [],
    metrics: [],
    priority: 3,
    status: 'DRAFT',
    source: 'PDF_IMPORT',
  },
];

export const SEED_SUGGESTIONS: Suggestion[] = [
  {
    id: 'sug-1',
    bulletId: 'exp-telco-api-1',
    originalText:
      'Built REST endpoints in Spring Boot for a train-ticket booking feature, with integration tests on PostgreSQL in Testcontainers.',
    proposedText:
      'Built and tested REST endpoints in Spring Boot for train-ticket booking, with PostgreSQL integration tests in Testcontainers.',
    rationale: 'Shorter, and leads with the verb pair recruiters scan for.',
    flags: [],
    flagDetails: [],
    status: 'PENDING',
    createdBy: 'AGENT',
    createdAt: iso(3 * 60 * MIN),
  },
  {
    id: 'sug-2',
    bulletId: 'proj-jobradar-1',
    originalText:
      'Designed an event-driven system of Spring Boot services on Kafka with a transactional outbox and per-service PostgreSQL.',
    proposedText:
      'Designed an event-driven system of 10 Spring Boot services on Kafka and Kubernetes, with a transactional outbox and per-service PostgreSQL.',
    rationale: 'Adds scale and deployment context, which backend postings ask for.',
    flags: ['NEW_SKILL', 'NEW_NUMBER'],
    flagDetails: ['NEW_SKILL: Kubernetes', 'NEW_NUMBER: 10'],
    status: 'PENDING',
    createdBy: 'AGENT',
    createdAt: iso(3 * 60 * MIN),
  },
  {
    id: 'sug-3',
    bulletId: 'proj-video-1',
    originalText:
      'Trained a CNN-LSTM model in PyTorch to pick keyframes, using transfer learning from an ImageNet backbone.',
    proposedText:
      'Trained a CNN-LSTM keyframe model in PyTorch with transfer learning from an ImageNet backbone, improving F-score by 12%.',
    rationale: 'A measured result makes the project concrete.',
    flags: ['NEW_NUMBER'],
    flagDetails: ['NEW_NUMBER: 12%'],
    status: 'PENDING',
    createdBy: 'AGENT',
    createdAt: iso(3 * 60 * MIN),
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
      coverNote:
        status === 'PROPOSED' && i === 1
          ? 'Your image classifier project is the closest match, and the role is hybrid in Cairo.'
          : null,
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

export function seedCvVersions(postings: MockPosting[]): CvVersion[] {
  return [0, 1, 2].map((i) => {
    const p = postings[i]!;
    return {
      id: mockId('cv', i + 1),
      postingId: p.id,
      baseCvId: mockId('bcv', (p.track % 3) + 1),
      bulletIds: SEED_BULLETS.slice(0, 7).map((b) => b.id),
      headline: 'Backend and AI engineering student',
      atsScore: 72 + i * 6,
      matchedKeywords: [...(TRACKS[p.track]?.keywords ?? [])].slice(0, 3),
      missingKeywords: p.track === 0 ? ['kubernetes', 'grpc'] : p.track === 1 ? ['mlops'] : ['graphql'],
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

export const SEED_CHANNELS: Channel[] = [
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
    target: 'demo@example.com',
    enabled: false,
    disabledReason: 'Turned off by you',
    createdAt: iso(7 * 24 * 60 * MIN),
  },
];

export const SEED_NOTIFICATION_PREFS: NotificationPrefs = {
  quietHours: { start: '23:00', end: '07:30' },
  timezone: 'Africa/Cairo',
  applyNowMinFit: 85,
  dailyPushCap: 10,
  digestEnabled: true,
  digestTime: '08:00',
  channels: { NTFY: true, EMAIL: true },
  email: 'demo@example.com',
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
        mode: 'GENERAL',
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
  ];
}
