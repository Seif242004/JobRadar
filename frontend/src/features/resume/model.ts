import type { CareerField } from '@/api/common';
import { z } from 'zod';

/**
 * The CV as a document: the header, then entries in the classic one-page order (education,
 * experience, projects, skills). It lives in the browser (localStorage) until the backend is
 * hosted, so nothing here is sent anywhere unless the user does it.
 */

const id = z.string().min(1);
const text = z.string().default('');

export const linkSchema = z.object({ label: text, url: text });

export const educationSchema = z.object({
  id,
  school: text,
  location: text,
  degree: text,
  start: text,
  end: text,
  details: text,
});

export const experienceSchema = z.object({
  id,
  role: text,
  company: text,
  /** The team or department, when the CV names one ("Network Automation Team"). */
  team: text,
  location: text,
  start: text,
  end: text,
  bullets: z.array(z.string()).default([]),
});

export const projectSchema = z.object({
  id,
  name: text,
  tech: text,
  /** What kind of project it was, as the CV says: "Academic Project", "Personal Project, Live". */
  kind: text,
  start: text,
  end: text,
  link: text,
  bullets: z.array(z.string()).default([]),
});

export const skillGroupSchema = z.object({ id, label: text, items: text });

/** A section JobRadar has no form for (Languages, Certifications, Awards …), kept word for word. */
export const extraSectionSchema = z.object({ id, heading: text, text });

/** The sections a CV can have, in the order they appear on the page. Extra ones go by id. */
export const SECTION_KEYS = ['summary', 'education', 'experience', 'projects', 'skills'] as const;
export type SectionKey = (typeof SECTION_KEYS)[number];

/** What reading the uploaded file showed about its layout. */
export const layoutSchema = z.object({
  columns: z.boolean().default(false),
  picture: z.boolean().default(false),
  panels: z.boolean().default(false),
  smallest: z.number().default(10),
  pages: z.number().default(1),
  /** No section on the page has a name, so nothing says where one ends. */
  untitled: z.boolean().default(false),
  /** The lines above the first section, as written. */
  header: z.array(z.string()).default([]),
});

export const DESIGNS = ['standard', 'classic', 'modern'] as const;

const resumeFields = z.object({
  version: z.literal(1).default(1),
  name: text,
  /** What the person is or wants to be, under the name: "Junior Accountant". */
  headline: text,
  email: text,
  phone: text,
  location: text,
  links: z.array(linkSchema).default([]),
  /** The opening paragraph (Professional Summary, Profile, About me). */
  summary: text,
  education: z.array(educationSchema).default([]),
  experience: z.array(experienceSchema).default([]),
  projects: z.array(projectSchema).default([]),
  skills: z.array(skillGroupSchema).default([]),
  extra: z.array(extraSectionSchema).default([]),
  /** Section titles as the CV wrote them ("AI & Machine Learning Projects"); empty means the default. */
  headings: z.record(z.string(), z.string()).default({}),
  /** Section order as on the page: section keys and extra section ids. Empty means the default. */
  order: z.array(z.string()).default([]),
  /** "pdf" when the CV came from an uploaded file, which stays the original. */
  origin: z.enum(['pdf', 'editor']).default('editor'),
  updatedAt: z.string().nullish(),
  /** "file" keeps the uploaded file's own look; "clean" sets the CV on JobRadar's plain page. */
  look: z.enum(['file', 'clean']).default('file'),
  /** How the clean page is set; missing is the standard one. */
  design: z.enum(DESIGNS).nullish().catch(null),
  layout: layoutSchema.nullish(),
  /** Suggestions the person chose to leave, by id. */
  skipped: z.array(z.string()).default([]),
  /** Lines of the file's header that were taken out. */
  dropped: z.array(z.string()).default([]),
});

export const resumeSchema = resumeFields.extend({
  /** The CV as it was read from the file, before any change: what the page is compared with. */
  read: resumeFields.nullish(),
});

export type Resume = z.infer<typeof resumeSchema>;
export type ResumeRead = z.infer<typeof resumeFields>;
export type Education = z.infer<typeof educationSchema>;
export type Experience = z.infer<typeof experienceSchema>;
export type Project = z.infer<typeof projectSchema>;
export type SkillGroup = z.infer<typeof skillGroupSchema>;
export type ResumeLink = z.infer<typeof linkSchema>;
export type ExtraSection = z.infer<typeof extraSectionSchema>;

export type Design = (typeof DESIGNS)[number];

/** The list sections, in the order the preview prints them. */
export const LIST_SECTIONS = ['education', 'experience', 'projects', 'skills'] as const;
export type ListSection = (typeof LIST_SECTIONS)[number];

let counter = 0;
/** Ids only need to be unique inside one CV; crypto is used when the browser has it. */
export function newId(prefix = 'e'): string {
  counter += 1;
  const random =
    typeof crypto !== 'undefined' && 'randomUUID' in crypto
      ? crypto.randomUUID().slice(0, 8)
      : Math.random().toString(36).slice(2, 10);
  return `${prefix}-${random}-${counter}`;
}

export const emptyEducation = (): Education => ({
  id: newId('edu'),
  school: '',
  location: '',
  degree: '',
  start: '',
  end: '',
  details: '',
});
export const emptyExperience = (): Experience => ({
  id: newId('exp'),
  role: '',
  company: '',
  team: '',
  location: '',
  start: '',
  end: '',
  bullets: [''],
});
export const emptyProject = (): Project => ({
  id: newId('prj'),
  name: '',
  tech: '',
  kind: '',
  start: '',
  end: '',
  link: '',
  bullets: [''],
});
export const emptySkillGroup = (): SkillGroup => ({ id: newId('skl'), label: '', items: '' });

/** "Technical Skills" is what an engineer's CV calls them; other fields just say "Skills". */
const headingsFor = (field: CareerField): Record<string, string> =>
  field === 'FINANCE' || field === 'BUSINESS' ? { skills: 'Skills' } : {};

export function emptyResume(field: CareerField = 'TECH'): Resume {
  return {
    version: 1,
    name: '',
    headline: '',
    email: '',
    phone: '',
    location: '',
    links: [],
    summary: '',
    education: [],
    experience: [],
    projects: [],
    skills: [],
    extra: [],
    headings: headingsFor(field),
    order: [],
    origin: 'editor',
    updatedAt: null,
    look: 'file',
    skipped: [],
    dropped: [],
  };
}

/** True when nothing worth keeping has been typed yet. */
export function isBlank(r: Resume): boolean {
  return (
    !r.name.trim() &&
    !r.email.trim() &&
    !r.summary.trim() &&
    r.extra.length === 0 &&
    r.education.length === 0 &&
    r.experience.length === 0 &&
    r.projects.length === 0 &&
    r.skills.length === 0
  );
}

/** Bullets that have text, so blank rows in the editor never reach the preview or the checker. */
export const filled = (bullets: string[]) => bullets.map((b) => b.trim()).filter(Boolean);

/** "Jun 2026 – Present", or just one side when only one is set. */
export function dateRange(start: string, end: string): string {
  const s = start.trim();
  const e = end.trim();
  if (s && e) return `${s} – ${e}`;
  return s || e;
}

/**
 * The sections in the order the CV has them: section keys and extra section ids. Sections the
 * order leaves out follow in the usual order, so a CV from an older version still shows everything.
 */
export function sectionOrder(r: Resume): string[] {
  const known = new Set<string>([...SECTION_KEYS, ...r.extra.map((x) => x.id)]);
  const out = r.order.filter((k, i) => known.has(k) && r.order.indexOf(k) === i);
  for (const k of [...SECTION_KEYS, ...r.extra.map((x) => x.id)]) if (!out.includes(k)) out.push(k);
  return out;
}

/** "Orbit Telecom, Network Automation Team": the company with its team. */
export const companyWithTeam = (company: string, team: string) =>
  [company.trim(), team.trim()].filter(Boolean).join(', ');

/** The whole CV as plain text, in reading order. The ATS checker reads this, like a parser would. */
export function resumeToText(r: Resume): string {
  const lines: string[] = [
    r.name,
    r.headline,
    [r.email, r.phone, r.location, ...r.links.map((l) => l.label)].join(' | '),
  ];
  const title = (key: string, fallback: string) => {
    return (r.headings[key] ?? '').trim() || fallback;
  };
  for (const key of sectionOrder(r)) {
    if (key === 'summary' && r.summary.trim()) lines.push(title(key, 'Summary'), r.summary);
    else if (key === 'education' && r.education.length) {
      lines.push(title(key, 'Education'));
      for (const e of r.education)
        lines.push(`${e.school} ${e.location}`, `${e.degree} ${dateRange(e.start, e.end)}`, e.details);
    } else if (key === 'experience' && r.experience.length) {
      lines.push(title(key, 'Experience'));
      for (const e of r.experience)
        lines.push(
          `${e.role} ${dateRange(e.start, e.end)}`,
          `${companyWithTeam(e.company, e.team)} ${e.location}`,
          ...filled(e.bullets),
        );
    } else if (key === 'projects' && r.projects.length) {
      lines.push(title(key, 'Projects'));
      for (const p of r.projects)
        lines.push(
          [p.name, p.tech].filter((x) => x.trim()).join(' | ') +
            ` ${[p.kind, dateRange(p.start, p.end)].filter(Boolean).join(' ')}`,
          ...filled(p.bullets),
        );
    } else if (key === 'skills' && r.skills.length) {
      lines.push(title(key, 'Technical Skills'));
      for (const s of r.skills) lines.push(`${s.label}: ${s.items}`);
    } else {
      const x = r.extra.find((e) => e.id === key);
      if (x?.text.trim()) lines.push(x.heading, x.text.replace(/\t/g, '  '));
    }
  }
  return lines.filter((l) => l.trim()).join('\n');
}

/** What a CV says, without the notes kept beside it. */
export function contentOf(r: Resume | ResumeRead): string {
  const {
    name,
    headline,
    email,
    phone,
    location,
    links,
    summary,
    education,
    experience,
    projects,
    skills,
    extra,
    headings,
    order,
    dropped,
  } = r;
  const lines = <T extends { bullets: string[] }>(a: T[]) =>
    a.map((e) => ({ ...e, bullets: e.bullets.filter((b) => b.trim()) }));
  return JSON.stringify([
    name,
    headline,
    email,
    phone,
    location,
    links,
    summary,
    education,
    lines(experience),
    lines(projects),
    skills,
    extra,
    headings,
    order,
    dropped,
  ]);
}

/** The headings JobRadar writes when a CV has none of its own. */
export const HEADINGS: Record<string, string> = {
  summary: 'Summary',
  education: 'Education',
  experience: 'Experience',
  projects: 'Projects',
  skills: 'Technical Skills',
};
export const headingOf = (r: Resume, key: string) =>
  r.extra.find((x) => x.id === key)?.heading ?? ((r.headings[key] ?? '').trim() || (HEADINGS[key] ?? key));

/** The CV as it was read from its file, kept from the first change on, so the page can follow every edit. */
export function withRead(next: Resume, before: Resume | null): Resume {
  if (next.read || before?.origin !== 'pdf') return next;
  const kept = { ...before };
  delete kept.read;
  return { ...next, read: kept };
}
