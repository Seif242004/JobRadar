import {
  emptyResume,
  newId,
  type Education,
  type Experience,
  type Project,
  type Resume,
  type SkillGroup,
} from './model';

/**
 * Turns the text of a CV (one string per line, in reading order) into a Resume. It is a best guess:
 * it finds the usual section headings, dates and bullets, and leaves the rest for the person to fix
 * in the editor. Nothing is invented; every value comes from a line of the CV.
 */

type SectionKind = 'education' | 'experience' | 'projects' | 'skills' | 'other';

const HEADINGS: [SectionKind, RegExp][] = [
  ['education', /^(education|academic background|academics)$/i],
  [
    'experience',
    /^(experience|work experience|professional experience|employment|work history|internships?|relevant experience|leadership( (and|&) activities)?|activities|volunteering|extracurricular( activities)?)$/i,
  ],
  ['projects', /^(projects|personal projects|academic projects|selected projects|technical projects)$/i],
  ['skills', /^(skills|technical skills|skills (and|&) interests|technologies|tools|core skills)$/i],
  [
    'other',
    /^(summary|profile|objective|about me|awards|honors|certifications|publications|languages|interests|references|courses|coursework)$/i,
  ],
];

const MONTH = '(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?';
const DATE = `(?:${MONTH}\\s+\\d{4}|\\d{1,2}\\/\\d{4}|\\d{4})`;
const RANGE = new RegExp(`(${DATE})\\s*(?:[-–—]|to)\\s*(${DATE}|present|current|now)`, 'i');
const SINGLE = new RegExp(`(${DATE}|present)\\s*$`, 'i');
const BULLET = /^\s*[•●▪◦‣∙·\-*–]\s*/;
const EMAIL = /[\w.+-]+@[\w-]+\.[\w.-]+/;
const PHONE = /\+?\d[\d\s().-]{7,}\d/;
const URL =
  /\b(?:https?:\/\/)?(?:www\.)?(?:linkedin\.com|github\.com|gitlab\.com|[\w-]+\.(?:dev|io|me|com|net|org))(?:\/[\w./%-]*)?/gi;

function headingOf(line: string): SectionKind | null {
  const t = line.replace(/[:\s]+$/, '').trim();
  if (t.length > 40) return null;
  for (const [kind, re] of HEADINGS) if (re.test(t)) return kind;
  return null;
}

/** Splits "Title  Jun 2025 – Present" into the text and its dates. */
function splitDates(line: string): { rest: string; start: string; end: string } {
  const range = RANGE.exec(line);
  if (range) {
    return {
      rest: flat(line.slice(0, range.index)).replace(/[\s|,–—-]+$/, ''),
      start: range[1] ?? '',
      end: titleCase(range[2] ?? ''),
    };
  }
  const single = SINGLE.exec(line);
  if (single && single.index > 0) {
    return {
      rest: flat(line.slice(0, single.index)).replace(/[\s|,–—-]+$/, ''),
      start: '',
      end: titleCase(single[1] ?? ''),
    };
  }
  return { rest: flat(line), start: '', end: '' };
}

const flat = (s: string) => s.replace(/\t/g, ' ').replace(/ +/g, ' ').trim();
const titleCase = (s: string) => (/^(present|current|now)$/i.test(s) ? 'Present' : s);

/** "Role, Company" / "Role at Company" / "Role | Company" / "Role — Company". */
function splitRole(s: string): [string, string] {
  const m = /^(.*?)\s+(?:at|@|\||—|–|-)\s+(.*)$/i.exec(s) ?? /^(.*?),\s+(.*)$/.exec(s);
  return m ? [(m[1] ?? '').trim(), (m[2] ?? '').trim()] : [s.trim(), ''];
}

/** "Name | React, Node" → name and tech. */
function splitProject(s: string): [string, string] {
  const m = /^(.*?)\s*[|–—:]\s*(.*)$/.exec(s);
  return m ? [(m[1] ?? '').trim(), (m[2] ?? '').trim()] : [s.trim(), ''];
}

const looksLikeLocation = (s: string) => /^[A-Z][\w.' -]+,\s*[A-Z][\w.' -]+$/.test(s.trim()) && s.length < 40;

export function parseResumeText(input: string[]): Resume {
  // Keep tabs (wide gaps on the page) and collapse every other run of spaces.
  const lines = input
    .map((l) =>
      l
        .replace(/[^\S\t]+/g, ' ')
        .replace(/ *\t[\t ]*/g, '\t')
        .trim(),
    )
    .filter(Boolean);
  const r = emptyResume();
  // Header: everything before the first section heading.
  const firstHeading = lines.findIndex((l) => headingOf(l) !== null);
  const headEnd = firstHeading === -1 ? lines.length : firstHeading;
  const head = lines.slice(0, headEnd);
  const contact = head.map(flat).join(' | ');
  r.name = flat(head.find((l) => !EMAIL.test(l) && !PHONE.test(l) && l.split(' ').length <= 5) ?? '');
  r.email = EMAIL.exec(contact)?.[0] ?? '';
  r.phone = PHONE.exec(contact.replace(EMAIL, ''))?.[0]?.trim() ?? '';
  r.links = [...new Set(contact.replace(EMAIL, ' ').match(URL) ?? [])]
    .filter((u) => /linkedin|github|gitlab|\.dev|\.io|\.me/i.test(u))
    .map((u) => ({
      label: u.replace(/^https?:\/\/(www\.)?/, ''),
      url: /^https?:/.test(u) ? u : `https://${u}`,
    }));
  r.location =
    head
      .flatMap((l) => l.split(/\s*[|•·\t]\s*/))
      .find((part) => looksLikeLocation(part) && !EMAIL.test(part) && part !== r.name) ?? '';

  let section: SectionKind = 'other';
  let edu: Education | null = null;
  let exp: Experience | null = null;
  let prj: Project | null = null;
  let lastBullets: string[] | null = null;

  for (const line of lines.slice(headEnd)) {
    const heading = headingOf(line);
    if (heading) {
      section = heading;
      edu = exp = prj = null;
      lastBullets = null;
      continue;
    }
    const isBullet = BULLET.test(line);
    const rawLine = line.replace(BULLET, '');
    const textLine = flat(rawLine);

    if (section === 'skills') {
      const m = /^([^:]{2,30}):\s*(.+)$/.exec(textLine);
      const group: SkillGroup = m
        ? { id: newId('skl'), label: (m[1] ?? '').trim(), items: (m[2] ?? '').trim() }
        : { id: newId('skl'), label: r.skills.length ? 'Other' : 'Skills', items: textLine };
      r.skills.push(group);
      continue;
    }
    if (section === 'other') continue;

    if (isBullet && lastBullets) {
      lastBullets.push(textLine);
      continue;
    }
    // A line that is not a bullet, has no dates and follows a bullet continues that bullet.
    const { rest, start, end } = splitDates(textLine);
    const dated = Boolean(start || end);
    if (!isBullet && !dated && lastBullets?.length && /^[a-z(]/.test(textLine)) {
      const last = lastBullets.length - 1;
      lastBullets[last] = `${lastBullets[last] ?? ''} ${textLine}`;
      continue;
    }

    if (section === 'education') {
      if (dated || !edu) {
        // A new school: "School  City, Country" and/or "Degree  Dates".
        if (edu && dated && !edu.start && !edu.end && !edu.degree) {
          edu.degree = rest;
          edu.start = start;
          edu.end = end;
          continue;
        }
        const loc = dated ? null : splitLocation(rawLine);
        edu = {
          id: newId('edu'),
          school: loc?.rest.length ? loc.rest : rest,
          location: loc?.location ?? '',
          degree: '',
          start,
          end,
          details: '',
        };
        r.education.push(edu);
      } else if (!edu.degree) {
        const loc = splitLocation(rawLine);
        if (loc && !edu.location) {
          edu.school = edu.school || loc.rest;
          edu.location = loc.location;
        } else edu.degree = textLine;
      } else {
        edu.details = [edu.details, textLine].filter(Boolean).join(' ');
      }
      lastBullets = null;
      continue;
    }

    if (section === 'experience') {
      if (dated) {
        const [role, company] = splitRole(rest);
        exp = { id: newId('exp'), role, company, location: '', start, end, bullets: [] };
        r.experience.push(exp);
        lastBullets = exp.bullets;
      } else if (exp && !isBullet && exp.bullets.length === 0) {
        // Jake's layout: the second line is "Company  City, Country".
        const loc = splitLocation(rawLine);
        if (loc) {
          exp.company = exp.company || loc.rest;
          exp.location = loc.location;
        } else if (!exp.company) exp.company = textLine;
        else exp.bullets.push(textLine);
      } else if (exp) {
        exp.bullets.push(textLine);
      } else {
        const [role, company] = splitRole(rest);
        exp = { id: newId('exp'), role, company, location: '', start: '', end: '', bullets: [] };
        r.experience.push(exp);
        lastBullets = exp.bullets;
      }
      continue;
    }

    // Projects.
    if (dated || (!isBullet && (!prj || prj.bullets.length > 0))) {
      const [name, tech] = splitProject(rest);
      prj = { id: newId('prj'), name, tech, start, end, link: '', bullets: [] };
      r.projects.push(prj);
      lastBullets = prj.bullets;
    } else if (prj) {
      prj.bullets.push(textLine);
    }
  }

  for (const e of r.experience) if (e.bullets.length === 0) e.bullets.push('');
  for (const p of r.projects) if (p.bullets.length === 0) p.bullets.push('');
  return r;
}

/**
 * "Acme Corp<TAB>Cairo, Egypt" → { rest: "Acme Corp", location: "Cairo, Egypt" }. The tab marks a wide
 * gap on the page, which is how a right-aligned place or date comes out of a PDF.
 */
function splitLocation(line: string): { rest: string; location: string } | null {
  const parts = line
    .split('\t')
    .map((p) => p.trim())
    .filter(Boolean);
  const last = parts[parts.length - 1] ?? '';
  if (parts.length > 1 && looksLikeLocation(last))
    return { rest: parts.slice(0, -1).join(' '), location: last };
  return looksLikeLocation(line) ? { rest: '', location: line.trim() } : null;
}
