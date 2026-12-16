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
  location: text,
  start: text,
  end: text,
  bullets: z.array(z.string()).default([]),
});

export const projectSchema = z.object({
  id,
  name: text,
  tech: text,
  start: text,
  end: text,
  link: text,
  bullets: z.array(z.string()).default([]),
});

export const skillGroupSchema = z.object({ id, label: text, items: text });

export const resumeSchema = z.object({
  version: z.literal(1).default(1),
  name: text,
  email: text,
  phone: text,
  location: text,
  links: z.array(linkSchema).default([]),
  education: z.array(educationSchema).default([]),
  experience: z.array(experienceSchema).default([]),
  projects: z.array(projectSchema).default([]),
  skills: z.array(skillGroupSchema).default([]),
  updatedAt: z.string().nullish(),
});

export type Resume = z.infer<typeof resumeSchema>;
export type Education = z.infer<typeof educationSchema>;
export type Experience = z.infer<typeof experienceSchema>;
export type Project = z.infer<typeof projectSchema>;
export type SkillGroup = z.infer<typeof skillGroupSchema>;
export type ResumeLink = z.infer<typeof linkSchema>;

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
  location: '',
  start: '',
  end: '',
  bullets: [''],
});
export const emptyProject = (): Project => ({
  id: newId('prj'),
  name: '',
  tech: '',
  start: '',
  end: '',
  link: '',
  bullets: [''],
});
export const emptySkillGroup = (): SkillGroup => ({ id: newId('skl'), label: '', items: '' });

export function emptyResume(): Resume {
  return {
    version: 1,
    name: '',
    email: '',
    phone: '',
    location: '',
    links: [],
    education: [],
    experience: [],
    projects: [],
    skills: [],
    updatedAt: null,
  };
}

/** True when nothing worth keeping has been typed yet. */
export function isBlank(r: Resume): boolean {
  return (
    !r.name.trim() &&
    !r.email.trim() &&
    r.education.length === 0 &&
    r.experience.length === 0 &&
    r.projects.length === 0 &&
    r.skills.length === 0
  );
}

/**
 * A sample in the shape of Jake Gutierrez's one-page resume template (MIT licensed): name and
 * contact line, then Education, Experience, Projects and Technical Skills. The person is made up.
 */
export function sampleResume(): Resume {
  return {
    version: 1,
    name: 'Nour Hassan',
    email: 'nour.hassan@example.com',
    phone: '+20 100 000 0000',
    location: 'Cairo, Egypt',
    links: [
      { label: 'linkedin.com/in/nour-hassan', url: 'https://linkedin.com/in/nour-hassan' },
      { label: 'github.com/nourhassan', url: 'https://github.com/nourhassan' },
    ],
    education: [
      {
        id: newId('edu'),
        school: 'German University in Cairo',
        location: 'Cairo, Egypt',
        degree: 'Bachelor of Science in Computer Engineering, GPA 1.4 (German scale)',
        start: 'Sep 2022',
        end: 'Jul 2027',
        details: 'Relevant coursework: Data Structures, Operating Systems, Databases, Computer Graphics',
      },
    ],
    experience: [
      {
        id: newId('exp'),
        role: 'Software Engineering Intern',
        company: 'Nile Logistics',
        location: 'Cairo, Egypt',
        start: 'Jun 2026',
        end: 'Sep 2026',
        bullets: [
          'Built a Spring Boot service that tracks 12,000 daily shipments, replacing a nightly batch job and cutting status delays from 24 hours to 5 minutes',
          'Designed PostgreSQL indexes for the order search page, bringing p95 latency down from 1.8 s to 220 ms',
          'Added contract tests with Testcontainers to the CI pipeline, catching 9 breaking API changes before release',
        ],
      },
      {
        id: newId('exp'),
        role: 'Teaching Assistant, Computer Programming Lab',
        company: 'German University in Cairo',
        location: 'Cairo, Egypt',
        start: 'Feb 2025',
        end: 'Present',
        bullets: [
          'Lead weekly Java labs for 60 first-year students and grade assignments with an automated JUnit harness',
          'Wrote 14 debugging exercises now used across all lab groups',
        ],
      },
    ],
    projects: [
      {
        id: newId('prj'),
        name: 'Orbit Renderer',
        tech: 'C++, OpenGL, GLSL',
        start: 'Jan 2026',
        end: 'Mar 2026',
        link: '',
        bullets: [
          'Wrote a deferred renderer with shadow mapping and SSAO that holds 60 fps with 200 dynamic lights',
          'Profiled draw calls with RenderDoc and batched static meshes, halving frame time on integrated GPUs',
        ],
      },
      {
        id: newId('prj'),
        name: 'Course Helper Bot',
        tech: 'Python, FastAPI, PostgreSQL, React',
        start: 'Oct 2025',
        end: 'Dec 2025',
        link: '',
        bullets: [
          'Built a web app that answers questions from 300 pages of lecture notes using retrieval and an LLM',
          'Used by 450 students in its first exam season, with answers citing the slide they came from',
        ],
      },
    ],
    skills: [
      { id: newId('skl'), label: 'Languages', items: 'Java, C++, Python, TypeScript, SQL, Luau' },
      { id: newId('skl'), label: 'Frameworks', items: 'Spring Boot, React, FastAPI, OpenGL' },
      { id: newId('skl'), label: 'Developer Tools', items: 'Git, Docker, GitHub Actions, Blender, Maya' },
    ],
    updatedAt: null,
  };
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

/** The whole CV as plain text, in reading order. The ATS checker reads this, like a parser would. */
export function resumeToText(r: Resume): string {
  const lines: string[] = [
    r.name,
    [r.email, r.phone, r.location, ...r.links.map((l) => l.label)].join(' | '),
  ];
  if (r.education.length) {
    lines.push('Education');
    for (const e of r.education)
      lines.push(`${e.school} ${e.location}`, `${e.degree} ${dateRange(e.start, e.end)}`, e.details);
  }
  if (r.experience.length) {
    lines.push('Experience');
    for (const e of r.experience)
      lines.push(
        `${e.role} ${dateRange(e.start, e.end)}`,
        `${e.company} ${e.location}`,
        ...filled(e.bullets),
      );
  }
  if (r.projects.length) {
    lines.push('Projects');
    for (const p of r.projects)
      lines.push(`${p.name} | ${p.tech} ${dateRange(p.start, p.end)}`, ...filled(p.bullets));
  }
  if (r.skills.length) {
    lines.push('Technical Skills');
    for (const s of r.skills) lines.push(`${s.label}: ${s.items}`);
  }
  return lines.filter((l) => l.trim()).join('\n');
}
