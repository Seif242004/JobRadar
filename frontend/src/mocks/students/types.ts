import type { CareerField } from '@/api/common';
import type { Bullet, Suggestion } from '@/api/profile';

/** One of the three kinds of role a sample student looks for, and what the demo says about it. */
export interface Track {
  name: string;
  /** Its one-page CV, when that has a name of its own. */
  cvName?: string;
  roles: readonly string[];
  /** What the bullets are tagged with. */
  keywords: readonly string[];
  /** Titles of the postings made up for it. */
  titles: readonly string[];
  /** Why a posting fits, so the reason always talks about the right kind of job. */
  reasons: readonly string[];
  /** The same for a student posting. */
  studentFit: string;
  /** A short note on why a proposed application fits. */
  coverNote: string;
  /** What the CV's summary says the person brings. */
  focus: string;
  /** What its postings ask for. */
  asks: string;
  /** What the CV check finds missing. */
  missing: readonly string[];
}

/** A hand-written posting: these cover the student filters and the countries the random ones never reach. */
export interface PostingRow {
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
}

/** The demo's made-up person for one field. Every company, school, project and number is invented. */
export interface Student {
  field: CareerField;
  person: { name: string; email: string; site: string; school: string; summary: string };
  /** The summary on the CV the demo starts with. */
  cvSummary: string;
  headline: string;
  degree: string;
  /** When the degree ends, as the CV shows it. */
  graduates: string;
  groups: readonly { name: string; dates: string; subtitle: string | null }[];
  excludeKeywords: readonly string[];
  tracks: readonly [Track, Track, Track];
  companies: readonly string[];
  /** Where its jobs are, when they are not the usual places. */
  places?: readonly { location: string; remote: string }[];
  /** What someone in the role does, as list items. */
  duties: readonly string[];
  /** Who the team is: "a small product team". */
  team: string;
  postings: readonly PostingRow[];
  bullets: readonly Bullet[];
  /** Which bullets each one-page CV starts from, by track. */
  baseCvBullets: readonly [string[], string[], string[]];
  /** Keywords as a CV would write them. */
  skillNames: Readonly<Record<string, string>>;
  /** What a CV PDF import adds: DRAFT bullets the user confirms or discards. */
  drafts: readonly Omit<Bullet, 'id' | 'position'>[];
  suggestions: readonly Omit<Suggestion, 'status' | 'createdBy' | 'createdAt'>[];
  interviewNote: string;
  /** The conversation the copilot page opens with; the answer goes on after the posting's name. */
  chat: { question: string; because: string };
  liveTitles: readonly string[];
}

type Written = Omit<Bullet, 'position'>;

/** A bullet of the sample CV. */
export const bullet = (
  id: string,
  section: Bullet['section'],
  group: string | null,
  text: string,
  tags: string[] = [],
  skills: string[] = [],
  metrics: string[] = [],
  priority = 3,
): Written => ({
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

export const numbered = (bullets: Written[]): Bullet[] => bullets.map((x, i) => ({ ...x, position: i }));

export const draft = (
  section: Bullet['section'],
  group: string | null,
  text: string,
  skills: string[] = [],
  metrics: string[] = [],
): Omit<Bullet, 'id' | 'position'> => ({
  section,
  group,
  text,
  tags: [],
  skills,
  metrics,
  priority: 3,
  status: 'DRAFT',
  source: 'PDF_IMPORT',
});

/** One-page CVs: all the experience, the given projects, then everything that is on each of them. */
export const cvOf = (bullets: readonly Bullet[], ...projects: string[]): string[] => [
  ...bullets.filter((x) => x.section === 'EXPERIENCE').map((x) => x.id),
  ...projects,
  ...bullets.filter((x) => !['EXPERIENCE', 'PROJECT'].includes(x.section)).map((x) => x.id),
];
