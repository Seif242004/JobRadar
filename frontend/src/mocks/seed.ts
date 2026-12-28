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
/** On the hour, some days ahead. */
const inDays = (days: number, hour: number) => {
  const at = new Date(Date.now() + days * 86_400_000);
  at.setHours(hour, 0, 0, 0);
  return at.toISOString();
};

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
    'Spring Boot and PostgreSQL match your clinic appointment API bullets.',
    'Kafka and the transactional outbox appear in your Sabil Delivery internship.',
    'REST API design and testing match your two backend internships.',
  ],
  1: [
    'Strong overlap with your PyTorch receipt reader and its fine-tuning.',
    'Close to your Handbook Assistant, which pairs retrieval with an LLM.',
    'Your Python data work at Wadi Energy covers most of what the team asks for.',
  ],
  2: [
    'React and TypeScript match your clinic admin page and Souq Price Watch.',
    'Souq Price Watch covers the Next.js and Node.js side of this role.',
    'The stack matches your Spring Boot and React work at Saqqara Clinics.',
  ],
};

/** Why a student posting fits, by track. */
const STUDENT_FIT = [
  'Your Spring Boot internships at Sabil Delivery and Saqqara Clinics match its stack.',
  'Your PyTorch receipt reader and Python data work match what the team asks for.',
  'Your React and Node.js work, like Souq Price Watch, matches its stack.',
];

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
        ? `Open to students like you. ${STUDENT_FIT[row.track % 3] ?? ''}`.trim()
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
      bestBullets: SEED_BULLETS.filter(
        (b) =>
          (b.section === 'EXPERIENCE' || b.section === 'PROJECT') &&
          b.tags.some((t) => (track?.keywords as readonly string[] | undefined)?.includes(t)),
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

/** The demo's made-up person. Every company, school, project and number here is invented. */
export const PERSON = {
  name: 'Layla Mansour',
  email: 'layla.mansour@example.com',
  site: 'https://layla-mansour.example.com',
  school: 'Corniche University of Technology',
  summary:
    'Final-year Computer Engineering student with four internships across delivery, health care, energy and web agency work, with a measured result in each.',
} as const;

/** Section groups as the CV shows them: "role · company" or "project · stack". */
const G = {
  sabil: 'Backend Engineering Intern · Sabil Delivery',
  saqqara: 'Software Engineering Intern · Saqqara Clinics',
  wadi: 'Data Engineering Intern · Wadi Energy',
  nakhla: 'Web Developer Intern · Nakhla Studio',
  receipt: 'Arabic Receipt Reader · PyTorch, Hugging Face, FastAPI',
  handbook: 'Handbook Assistant · Python, LLMs, pgvector',
  souq: 'Souq Price Watch · TypeScript, Next.js, Node.js',
  edu: `BSc Computer Engineering · ${PERSON.school}`,
  ta: `Teaching Assistant, Data Structures · ${PERSON.school}`,
  hack: 'Second Place · Cairo Student Fintech Hackathon',
} as const;
export const SEED_GROUPS = G;

type SeedBullet = Omit<Bullet, 'position'>;
const b = (
  id: string,
  section: Bullet['section'],
  group: string | null,
  text: string,
  tags: string[],
  skills: string[],
  metrics: string[] = [],
  priority = 3,
): SeedBullet => ({
  id,
  section,
  group,
  text,
  tags,
  skills,
  metrics,
  priority,
  status: 'ACTIVE',
  source: 'SEED_IMPORT',
});

export const SEED_BULLETS: Bullet[] = (
  [
    b(
      'exp-sabil-1',
      'EXPERIENCE',
      G.sabil,
      'Built an order-tracking service in Spring Boot (Java 21) that streams courier locations over WebSockets for 40,000 orders a day, with a polling fallback for older versions of the app.',
      ['java', 'spring'],
      ['Java', 'Spring Boot', 'WebSockets'],
      ['40,000'],
      5,
    ),
    b(
      'exp-sabil-2',
      'EXPERIENCE',
      G.sabil,
      'Moved order events onto Kafka with a transactional outbox, ending duplicate notifications after retries.',
      ['kafka', 'java'],
      ['Kafka'],
      [],
      5,
    ),
    b(
      'exp-sabil-3',
      'EXPERIENCE',
      G.sabil,
      'Cut restaurant search from 900 ms to 140 ms at p95 with PostgreSQL trigram indexes and a Redis cache.',
      ['postgresql'],
      ['PostgreSQL', 'Redis'],
      ['900 ms', '140 ms'],
      4,
    ),
    b(
      'exp-saqqara-1',
      'EXPERIENCE',
      G.saqqara,
      'Built appointment and reminder REST APIs in Spring Boot and PostgreSQL, now used by 12 clinics.',
      ['java', 'spring', 'postgresql'],
      ['Spring Boot', 'PostgreSQL'],
      ['12'],
      4,
    ),
    b(
      'exp-saqqara-2',
      'EXPERIENCE',
      G.saqqara,
      'Added a React and TypeScript admin page where clinic staff manage schedules and missed visits.',
      ['react', 'typescript'],
      ['React', 'TypeScript'],
      [],
      3,
    ),
    b(
      'exp-saqqara-3',
      'EXPERIENCE',
      G.saqqara,
      'Raised service test coverage from 41% to 78% with JUnit 5 and Testcontainers.',
      ['java'],
      ['JUnit', 'Testcontainers'],
      ['41%', '78%'],
      3,
    ),
    b(
      'exp-wadi-1',
      'EXPERIENCE',
      G.wadi,
      'Wrote Python ETL jobs that load 2 million smart-meter readings a day into a PostgreSQL warehouse.',
      ['python', 'postgresql'],
      ['Python', 'PostgreSQL'],
      ['2 million'],
      3,
    ),
    b(
      'exp-wadi-2',
      'EXPERIENCE',
      G.wadi,
      'Trained a scikit-learn model that flags faulty meters, catching 87% of the faults later found on site.',
      ['python'],
      ['Python', 'scikit-learn'],
      ['87%'],
      3,
    ),
    b(
      'exp-wadi-3',
      'EXPERIENCE',
      G.wadi,
      'Built a Grafana dashboard that shows daily load per district for the operations team.',
      ['python'],
      ['Grafana'],
      [],
      2,
    ),
    b(
      'exp-nakhla-1',
      'EXPERIENCE',
      G.nakhla,
      'Built 4 client websites in React with a headless CMS, each scoring over 90 for performance in Lighthouse.',
      ['react'],
      ['React'],
      ['4', '90'],
      2,
    ),
    b(
      'exp-nakhla-2',
      'EXPERIENCE',
      G.nakhla,
      'Wrote a Node.js script that resized and compressed 3,000 product photos, cutting page weight by 60%.',
      ['node'],
      ['Node.js'],
      ['3,000', '60%'],
      2,
    ),
    b(
      'proj-receipt-1',
      'PROJECT',
      G.receipt,
      'Fine-tuned a vision transformer in PyTorch on 1,500 labelled Arabic receipts, reaching 92% field accuracy.',
      ['pytorch', 'python', 'nlp'],
      ['PyTorch', 'Hugging Face'],
      ['1,500', '92%'],
      4,
    ),
    b(
      'proj-receipt-2',
      'PROJECT',
      G.receipt,
      'Served the model with FastAPI in Docker; one receipt takes 1.4 s on a laptop CPU.',
      ['python'],
      ['FastAPI', 'Docker'],
      ['1.4 s'],
      3,
    ),
    b(
      'proj-receipt-3',
      'PROJECT',
      G.receipt,
      'Added blur, skew and low-light augmentation for phone photos, which added 6 points of accuracy.',
      ['pytorch', 'python'],
      ['PyTorch'],
      ['6'],
      2,
    ),
    b(
      'proj-handbook-1',
      'PROJECT',
      G.handbook,
      'Built a retrieval chatbot over a 200-page student handbook with an open LLM and pgvector that answers in Arabic and English and names the page each answer comes from.',
      ['llm', 'nlp', 'python'],
      ['LLMs', 'pgvector'],
      ['200'],
      4,
    ),
    b(
      'proj-handbook-2',
      'PROJECT',
      G.handbook,
      'Wrote a 120-question test set; retrieval tuning lifted correct answers from 64% to 85%.',
      ['llm'],
      ['LLMs'],
      ['120', '64%', '85%'],
      3,
    ),
    b(
      'proj-souq-1',
      'PROJECT',
      G.souq,
      'Built a Next.js and Node.js app that tracks grocery prices across 6 online stores and emails price-drop alerts.',
      ['react', 'typescript', 'node'],
      ['Next.js', 'Node.js', 'TypeScript'],
      ['6'],
      4,
    ),
    b(
      'proj-souq-2',
      'PROJECT',
      G.souq,
      'A nightly Playwright scraper stores 30,000 prices a week in PostgreSQL; 150 people joined in month one.',
      ['node', 'postgresql'],
      ['Playwright', 'PostgreSQL'],
      ['30,000', '150'],
      3,
    ),
    b(
      'proj-souq-3',
      'PROJECT',
      G.souq,
      'Wrote end-to-end tests in Playwright that run on every pull request in GitHub Actions.',
      ['typescript', 'node'],
      ['Playwright', 'GitHub Actions'],
      [],
      2,
    ),
    b(
      'edu-1',
      'EDUCATION',
      G.edu,
      'GPA 3.6 of 4.0. Courses: Distributed Systems, Databases, Machine Learning, Computer Networks.',
      [],
      [],
      ['3.6'],
      2,
    ),
    b('skills-lang', 'SKILL', null, 'Languages: Java, Python, TypeScript, SQL, C++', [], [], [], 1),
    b(
      'skills-backend',
      'SKILL',
      null,
      'Backend: Spring Boot, FastAPI, Node.js, REST APIs, Kafka, WebSockets, JUnit',
      [],
      [],
      [],
      1,
    ),
    b('skills-frontend', 'SKILL', null, 'Frontend: React, Next.js, TypeScript, Tailwind CSS', [], [], [], 1),
    b(
      'skills-ai',
      'SKILL',
      null,
      'Data and AI: PyTorch, Hugging Face, scikit-learn, pandas, LLMs, NLP, pgvector',
      [],
      [],
      [],
      1,
    ),
    b(
      'skills-tools',
      'SKILL',
      null,
      'Databases and tools: PostgreSQL, Redis, MongoDB, Docker, GitHub Actions, Linux',
      [],
      [],
      [],
      1,
    ),
    b(
      'act-ta-1',
      'OTHER',
      G.ta,
      'Led weekly Java labs for 45 second-year students and wrote 10 auto-graded exercises.',
      ['java'],
      ['Java'],
      ['45', '10'],
      1,
    ),
    b(
      'act-hack-1',
      'OTHER',
      G.hack,
      'Built a bill-splitting app with Spring Boot and React in 24 hours with a team of four; placed second of 40 teams.',
      ['java', 'react'],
      ['Spring Boot', 'React'],
      ['24', '40'],
      1,
    ),
  ] as SeedBullet[]
).map((x, i) => ({ ...x, position: i }));

/** Which bullets each one-page CV starts from, by track (backend, AI, full-stack): all the experience and the two closest projects. */
const EXPERIENCE_IDS = SEED_BULLETS.filter((x) => x.section === 'EXPERIENCE').map((x) => x.id);
const ALWAYS = [
  'act-ta-1',
  'act-hack-1',
  'edu-1',
  'skills-lang',
  'skills-backend',
  'skills-frontend',
  'skills-ai',
  'skills-tools',
];
export const BASE_CV_BULLETS: readonly [string[], string[], string[]] = [
  [
    ...EXPERIENCE_IDS,
    'proj-souq-1',
    'proj-souq-2',
    'proj-souq-3',
    'proj-handbook-1',
    'proj-handbook-2',
    ...ALWAYS,
  ],
  [
    ...EXPERIENCE_IDS,
    'proj-receipt-1',
    'proj-receipt-2',
    'proj-receipt-3',
    'proj-handbook-1',
    'proj-handbook-2',
    ...ALWAYS,
  ],
  [
    ...EXPERIENCE_IDS,
    'proj-souq-1',
    'proj-souq-2',
    'proj-souq-3',
    'proj-receipt-1',
    'proj-receipt-2',
    'proj-receipt-3',
    ...ALWAYS,
  ],
];

export function seedProfile(userId: string, onboarded: boolean): Profile {
  const backendCv = {
    id: mockId('bcv', 1),
    name: 'Backend',
    trackId: TRACKS[0].id,
    bulletIds: BASE_CV_BULLETS[0],
  };
  const aiCv = {
    id: mockId('bcv', 2),
    name: 'AI and ML',
    trackId: TRACKS[1].id,
    bulletIds: BASE_CV_BULLETS[1],
  };
  const webCv = {
    id: mockId('bcv', 3),
    name: 'Full-stack',
    trackId: TRACKS[2].id,
    bulletIds: BASE_CV_BULLETS[2],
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
  return {
    userId,
    header: {
      fullName: PERSON.name,
      headline: 'Final-year Computer Engineering student, backend and AI',
      email: PERSON.email,
      phone: null,
      location: 'Cairo, Egypt',
      links: [{ label: 'Portfolio', url: PERSON.site }],
      education: [
        {
          school: PERSON.school,
          degree: 'BSc Computer Engineering',
          start: '2022',
          end: '2027 (Expected)',
          details: null,
        },
      ],
      languages: ['Arabic (Native)', 'English (Fluent)', 'Spanish (Basic)'],
      groups: [
        { name: G.sabil, dates: 'Jul 2026 – Present', subtitle: 'Orders Team' },
        { name: G.saqqara, dates: 'Jan 2026 – Mar 2026', subtitle: 'Patient Portal Team' },
        { name: G.wadi, dates: 'Jul 2025 – Sep 2025', subtitle: 'Smart Metering Team' },
        { name: G.nakhla, dates: 'Jul 2024 – Sep 2024', subtitle: 'Client Websites Team' },
        { name: G.receipt, dates: 'Personal Project, 2026', subtitle: null },
        { name: G.handbook, dates: 'Course Project, 2025', subtitle: null },
        { name: G.souq, dates: 'Personal Project, 2025', subtitle: null },
        { name: G.ta, dates: 'Feb 2025 – Jun 2025', subtitle: null },
        { name: G.hack, dates: 'Nov 2025', subtitle: null },
      ],
    },
    preferences: {
      roles: ['Backend Engineer', 'AI Engineer', 'Full-stack Developer'],
      levels: ['INTERN', 'JUNIOR'],
      cities: ['Cairo', 'Giza', 'Alexandria'],
      remote: ['REMOTE', 'HYBRID', 'ONSITE'],
      aiConsent: true,
      jobTypes: ['FULL_TIME', 'INTERNSHIP', 'WORKING_STUDENT'],
      maxPostingAgeDays: 21,
      excludeKeywords: ['senior', 'lead', 'sales'],
      timezone: 'Africa/Cairo',
      dailyApplicationCap: 10,
      fields: ['TECH'],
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
    group: G.sabil,
    text: 'Built an order-tracking service in Spring Boot that streams courier locations over WebSockets.',
    tags: [],
    skills: ['Spring Boot'],
    metrics: [],
    priority: 3,
    status: 'DRAFT',
    source: 'PDF_IMPORT',
  },
  {
    section: 'EXPERIENCE',
    group: G.sabil,
    text: 'Cut the restaurant search API from 900ms to 140ms with trigram indexes and a Redis cache.',
    tags: [],
    skills: ['PostgreSQL', 'Redis'],
    metrics: ['900ms', '140ms'],
    priority: 3,
    status: 'DRAFT',
    source: 'PDF_IMPORT',
  },
  {
    section: 'PROJECT',
    group: G.receipt,
    text: 'Fine-tuned a vision transformer in PyTorch to read Arabic receipts.',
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
    bulletId: 'exp-saqqara-1',
    originalText:
      'Built appointment and reminder REST APIs in Spring Boot and PostgreSQL, now used by 12 clinics.',
    proposedText:
      'Built and shipped appointment and reminder REST APIs in Spring Boot and PostgreSQL, used by 12 clinics.',
    rationale: 'Leads with the verb pair recruiters scan for.',
    flags: [],
    flagDetails: [],
    status: 'PENDING',
    createdBy: 'AGENT',
    createdAt: iso(3 * 60 * MIN),
  },
  {
    id: 'sug-2',
    bulletId: 'exp-sabil-2',
    originalText:
      'Moved order events onto Kafka with a transactional outbox, ending duplicate notifications after retries.',
    proposedText:
      'Moved order events onto Kafka on Kubernetes with a transactional outbox, ending duplicate notifications across 3 services.',
    rationale: 'Adds scale and deployment context, which backend postings ask for.',
    flags: ['NEW_SKILL', 'NEW_NUMBER'],
    flagDetails: ['NEW_SKILL: Kubernetes', 'NEW_NUMBER: 3'],
    status: 'PENDING',
    createdBy: 'AGENT',
    createdAt: iso(3 * 60 * MIN),
  },
  {
    id: 'sug-3',
    bulletId: 'proj-receipt-2',
    originalText: 'Served the model with FastAPI in Docker; one receipt takes 1.4 s on a laptop CPU.',
    proposedText:
      'Served the receipt model with FastAPI in Docker, reading one receipt in 1.4 s on a laptop CPU and 0.2 s on a GPU.',
    rationale: 'A second measured result makes the project concrete.',
    flags: ['NEW_NUMBER'],
    flagDetails: ['NEW_NUMBER: 0.2 s'],
    status: 'PENDING',
    createdBy: 'AGENT',
    createdAt: iso(3 * 60 * MIN),
  },
];

/** A short note on why a proposed application fits, by track. */
const COVER_NOTES = [
  'Your Spring Boot and Kafka work at Sabil Delivery is the closest match.',
  'Your PyTorch receipt reader is the closest match to what the team builds.',
  'Souq Price Watch and the clinic admin page cover the stack this team uses.',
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
      coverNote: status === 'PROPOSED' && i === 1 ? COVER_NOTES[p.track % 3] : null,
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
      notes: status === 'INTERVIEW' ? 'Asked about my Spring Boot project. Prepare a short demo.' : null,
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

export function seedCvVersions(postings: MockPosting[]): CvVersion[] {
  return [0, 1, 2].map((i) => {
    const p = postings[i]!;
    return {
      id: mockId('cv', i + 1),
      postingId: p.id,
      baseCvId: mockId('bcv', (p.track % 3) + 1),
      bulletIds: BASE_CV_BULLETS[p.track % 3] ?? [],
      headline: null,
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
    target: PERSON.email,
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
  email: PERSON.email,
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
          content: `The strongest one is **${p.title}** at ${p.companyName}: your Spring Boot order service and its Kafka events at Sabil Delivery line up with its stack. [Open it](/postings/${p.id}).`,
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
