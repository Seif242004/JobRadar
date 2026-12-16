import {
  emptyResume,
  newId,
  type Education,
  type Experience,
  type Project,
  type Resume,
  type ResumeLink,
  type SkillGroup,
} from './model';

/**
 * Turns the lines of a CV, in reading order, into a Resume. It is a best guess: it finds the usual
 * section headings, entries, dates and bullets, and leaves the rest for the person to fix in the
 * editor. Nothing is invented; every value comes from the CV itself, and link addresses come from
 * the PDF's hyperlinks when it has them.
 *
 * Lines read from a PDF carry their position on the page, which settles the hard cases: an indented
 * line is a bullet even when its bullet is a drawn shape, and a line that follows one that reached
 * the right margin is the rest of that bullet, not a new entry.
 */

export interface ResumeLine {
  /** The words, with a tab for each wide gap (a right-aligned date or place). */
  text: string;
  /** Where the line starts on the page, in points; missing for plain text. */
  x?: number;
  /** Where the words start, after any bullet character. */
  textX?: number;
  /** Where the line ends. */
  right?: number;
  size?: number;
  bold?: boolean;
  /** Hyperlinks on the line: the text they cover and where they point. */
  links?: { text: string; url: string }[];
}

type SectionKind = 'contact' | 'education' | 'experience' | 'projects' | 'skills' | 'other';

const HEADINGS: [SectionKind, RegExp][] = [
  ['contact', /^(contact|contact (info|information|details)|personal (info|information|details))$/i],
  ['education', /^(education|academic background|academics|education (and|&) training)$/i],
  [
    'experience',
    /^((work|professional|relevant|technical|research|internship|industry|teaching|engineering) experience|experience|employment( history)?|work history|internships?|leadership( (and|&) (activities|involvement))?|activities|volunteering|volunteer experience|extracurricular( activities)?|positions)$/i,
  ],
  [
    'projects',
    /^((personal|academic|selected|technical|side|software|key|notable|university) projects|projects|projects (and|&) research|research projects)$/i,
  ],
  [
    'skills',
    /^(skills|technical skills|skills (and|&) (interests|tools|technologies)|technologies|tools|core (skills|competencies)|tech stack|competencies|programming languages)$/i,
  ],
  [
    'other',
    /^(summary|professional summary|profile|objective|about( me)?|awards|honou?rs( (and|&) awards)?|achievements|certifications?|certificates|licenses( (and|&) certifications)?|publications|languages|interests|hobbies|references|courses|relevant coursework|coursework)$/i,
  ],
];

const MONTH = '(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?';
const SEASON = '(?:spring|summer|fall|autumn|winter)';
const DATE = `(?:(?:${MONTH}|${SEASON})\\s*\\d{4}|\\d{1,2}[/.]\\d{4}|\\d{4})`;
const END = `(?:${DATE}|present|current|now|today|ongoing)`;
const RANGE_AT_END = new RegExp(`(${DATE})\\s*(?:[-–—]|to|until)\\s*(${END})\\s*$`, 'i');
const SINGLE_AT_END = new RegExp(`(?:^|[\\s(|,–—-])((?:expected\\s+)?${END})\\s*\\)?\\s*$`, 'i');
const BULLET = /^\s*[•●▪◦‣∙·○■□➢►▸*]\s*|^\s*[–-]\s+/;
const EMAIL = /[\w.+-]+@[\w-]+(?:\.[\w-]+)+/;
const PHONE = /\+?\(?\d[\d\s().-]{7,}\d/;
const BARE_URL =
  /\b(?:https?:\/\/[^\s|,;]+|(?:www\.)?(?:linkedin\.com|github\.com|gitlab\.com|behance\.net|dribbble\.com|kaggle\.com|leetcode\.com|medium\.com|[\w-]+\.(?:dev|io|me|app|ai|tech|site|page|github\.io|vercel\.app|netlify\.app))(?:\/[^\s|,;]*)?)/gi;
const DEGREE =
  /\b(b\.?\s?sc|m\.?\s?sc|b\.?\s?eng|m\.?\s?eng|b\.?a\.?|b\.?s\.?|m\.?s\.?|ph\.?d|bachelor|master|diploma|associate|doctor|mba|high school|a-levels?|igcse|abitur)\b/i;

const flat = (s: string) => s.replace(/\t/g, ' ').replace(/ +/g, ' ').trim();
const present = (s: string) => (/^(present|current|now|today|ongoing)$/i.test(s) ? 'Present' : s);
const startsLower = (s: string) => /^[a-z(&,;%]/.test(s);

interface Line {
  /** Words with tabs kept, bullet removed. */
  raw: string;
  text: string;
  glyph: boolean;
  x: number;
  right: number;
  size: number;
  bold: boolean;
  links: { text: string; url: string }[];
}

function headingOf(text: string): SectionKind | null {
  const t = flat(text)
    .replace(/^[^\p{L}]+|[^\p{L})]+$/gu, '')
    .trim();
  if (!t || t.length > 48) return null;
  const variants = [
    t,
    // Small caps come out as "E DUCATION" or "T ECHNICAL S KILLS".
    t.replace(/\b(\p{Lu})\s(?=\p{Lu}{2,})/gu, '$1'),
    // Letter-spaced headings: "E X P E R I E N C E".
    /^(\p{L}\s)+\p{L}$/u.test(t) ? t.replace(/\s/g, '') : t,
  ];
  for (const v of variants) for (const [kind, re] of HEADINGS) if (re.test(v)) return kind;
  return null;
}

/** Splits "Title<TAB>Jun 2025 – Present" into the text and its dates. Only dates at the end count. */
function splitDates(raw: string): { rest: string; start: string; end: string } {
  const tryPart = (part: string) => {
    const range = RANGE_AT_END.exec(part);
    if (range) return { index: range.index, start: range[1] ?? '', end: present(range[2] ?? '') };
    const single = SINGLE_AT_END.exec(part);
    if (single?.[1]) {
      const at = part.length - single[0].length + single[0].indexOf(single[1]);
      // A bare year needs a gap or a separator before it, so "Windows 2000" stays text.
      if (at > 0 || part.trim() === single[1])
        return { index: at, start: '', end: present(single[1].replace(/^expected\s+/i, '')) };
    }
    return null;
  };
  const whole = tryPart(raw);
  if (whole) return { rest: trimSep(raw.slice(0, whole.index)), start: whole.start, end: whole.end };
  // Dates in the middle of a line: "Role<TAB>Jun 2025 – Present<TAB>Cairo".
  const parts = raw.split('\t');
  for (let i = parts.length - 2; i >= 1; i--) {
    const hit = tryPart(parts[i] ?? '');
    if (hit?.index === 0) {
      const rest = [...parts.slice(0, i), ...parts.slice(i + 1)].join('\t');
      return { rest: trimSep(rest), start: hit.start, end: hit.end };
    }
  }
  return { rest: raw.trim(), start: '', end: '' };
}

const trimSep = (s: string) => s.replace(/[\s|,–—(-]+$/, '').trim();

/** "Role, Company" / "Role at Company" / "Role | Company" / "Role — Company". */
function splitRole(s: string): [string, string] {
  const m = /^(.*?)\s+(?:at|@|\||—|–|-)\s+(.*)$/i.exec(s) ?? /^(.*?),\s+(.*)$/.exec(s);
  return m ? [(m[1] ?? '').trim(), (m[2] ?? '').trim()] : [s.trim(), ''];
}

/** "Name | React, Node" → name and tech. */
function splitProject(s: string): [string, string] {
  const m = /^(.*?)\s*(?:[|–—:]|\s-\s)\s*(.*)$/.exec(s);
  return m ? [(m[1] ?? '').trim(), (m[2] ?? '').trim()] : [s.trim(), ''];
}

const looksLikeLocation = (s: string) => {
  const t = s.trim();
  return (
    t.length < 40 &&
    (/^[\p{Lu}][\p{L}.' -]+,\s*[\p{Lu}][\p{L}.' -]+$/u.test(t) || /^(remote|hybrid|on-?site)$/i.test(t))
  );
};

/**
 * "Acme Corp<TAB>Cairo, Egypt" → { rest: "Acme Corp", location: "Cairo, Egypt" }. Also takes the
 * place off the end of "Orbit Labs, Cairo, Egypt".
 */
function splitLocation(line: string): { rest: string; location: string } | null {
  const parts = line
    .split('\t')
    .map((p) => p.trim())
    .filter(Boolean);
  const last = parts[parts.length - 1] ?? '';
  if (parts.length > 1 && looksLikeLocation(last))
    return { rest: parts.slice(0, -1).join(' '), location: last };
  const text = flat(line);
  if (looksLikeLocation(text)) return { rest: '', location: text };
  const tail = /^(.+?),\s*([\p{Lu}][\p{L}.' -]+,\s*[\p{Lu}][\p{L}.' -]+)$/u.exec(text);
  if (tail?.[1] && tail[2] && looksLikeLocation(tail[2])) return { rest: tail[1], location: tail[2] };
  return null;
}

function toLine(input: string | ResumeLine): Line {
  const l = typeof input === 'string' ? { text: input } : input;
  const cleaned = l.text
    .replace(/[^\S\t]+/g, ' ')
    .replace(/ *\t[\t ]*/g, '\t')
    .trim();
  const glyph = BULLET.test(cleaned);
  const raw = cleaned.replace(BULLET, '');
  return {
    raw,
    text: flat(raw),
    glyph,
    x: l.textX ?? l.x ?? 0,
    right: l.right ?? 0,
    size: l.size ?? 0,
    bold: l.bold ?? false,
    links: (l.links ?? []).filter((k) => /^(https?:|mailto:)/i.test(k.url)),
  };
}

export function parseResumeText(input: (string | ResumeLine)[]): Resume {
  const all = input.map(toLine).filter((l) => l.text);
  const geo = input.some(
    (l) => typeof l !== 'string' && typeof l.x === 'number' && typeof l.right === 'number',
  );

  // Split into the header (before the first heading) and sections.
  const header: Line[] = [];
  const sections: { kind: SectionKind; lines: Line[] }[] = [];
  for (const line of all) {
    const kind = line.glyph ? null : headingOf(line.raw);
    if (kind) sections.push({ kind, lines: [] });
    else if (sections.length) sections[sections.length - 1]?.lines.push(line);
    else header.push(line);
  }
  for (const s of sections) if (s.kind === 'contact') header.push(...s.lines);

  const r = emptyResume();
  readHeader(r, header, all);
  for (const s of sections) {
    if (s.kind === 'skills') r.skills.push(...readSkills(s.lines, geo));
    else if (s.kind === 'education' || s.kind === 'experience' || s.kind === 'projects') {
      for (const entry of entries(s.lines, geo)) {
        if (s.kind === 'education') r.education.push(toEducation(entry));
        else if (s.kind === 'experience') r.experience.push(toExperience(entry));
        else r.projects.push(toProject(entry));
      }
    }
  }
  for (const e of r.experience) if (e.bullets.length === 0) e.bullets.push('');
  for (const p of r.projects) if (p.bullets.length === 0) p.bullets.push('');
  return r;
}

// ---------------------------------------------------------------------------------------------
// Header

function readHeader(r: Resume, header: Line[], all: Line[]) {
  const text = header.map((l) => l.text).join(' | ');
  const mailto = header.flatMap((l) => l.links).find((k) => /^mailto:/i.test(k.url));
  r.email =
    mailto?.url.replace(/^mailto:/i, '').split('?')[0] ??
    EMAIL.exec(text)?.[0] ??
    EMAIL.exec(all.map((l) => l.text).join(' '))?.[0] ??
    '';

  // The name: the largest short line near the top that is not contact detail.
  const candidates = header
    .slice(0, 4)
    .filter((l) => !EMAIL.test(l.text) && !/\d{3}/.test(l.text) && !/https?:|www\.|\.com/i.test(l.text))
    .filter((l) => l.text.split(' ').length <= 5 && l.text.length <= 40);
  const nameLine = [...candidates].sort((a, b) => b.size - a.size)[0];
  r.name = nameLine ? tidyName(nameLine.text) : '';

  const withoutUrls = text.replace(EMAIL, ' ').replace(BARE_URL, ' ');
  const phone = withoutUrls
    .split(/\s*[|•·\t]\s*/)
    .map((part) => PHONE.exec(part)?.[0].trim() ?? '')
    .find((p) => (p.match(/\d/g)?.length ?? 0) >= 8 && !RANGE_AT_END.test(p));
  r.phone = phone ?? '';

  r.links = headerLinks(header, r.email);
  r.location =
    header
      .flatMap((l) => l.raw.split(/\s*[|•·\t]\s*|\s{2,}/))
      .map((p) => p.trim())
      .find((part) => looksLikeLocation(part) && !EMAIL.test(part) && part !== r.name) ?? '';
}

/** "OMAR FAROUK" → "Omar Farouk"; mixed case stays as written. */
function tidyName(s: string) {
  const t = flat(s);
  if (t !== t.toUpperCase()) return t;
  return t.toLowerCase().replace(/(^|[\s'-])(\p{L})/gu, (_, p: string, c: string) => p + c.toUpperCase());
}

const normalizeUrl = (u: string) =>
  u
    .trim()
    .replace(/^https?:\/\//i, '')
    .replace(/^www\./i, '')
    .replace(/[/.]+$/, '')
    .toLowerCase();

function headerLinks(header: Line[], email: string): ResumeLink[] {
  const out: ResumeLink[] = [];
  const seen = new Set<string>();
  const add = (label: string, url: string) => {
    const key = normalizeUrl(url);
    if (!key || seen.has(key) || /^(mailto|tel):/i.test(url) || key.includes('@')) return;
    seen.add(key);
    out.push({ label, url: /^https?:/i.test(url) ? url : `https://${url}` });
  };
  for (const line of header) {
    // Hyperlinks first: their address is the real one even when the text only says "GitHub".
    for (const link of line.links) {
      const shown = flat(link.text).replace(/^[|•·\s]+|[|•·\s]+$/g, '');
      add(!shown || shown.length > 60 ? normalizeUrl(link.url) : shown, link.url);
    }
    const covered = line.links.map((k) => flat(k.text).toLowerCase());
    const plain = email ? line.text.replace(email, ' ') : line.text;
    for (const m of plain.matchAll(BARE_URL)) {
      const shown = m[0].replace(/[).,;]+$/, '');
      if (covered.some((c) => c.includes(shown.toLowerCase()))) continue;
      add(shown.replace(/^https?:\/\/(www\.)?/i, ''), shown);
    }
  }
  return out;
}

// ---------------------------------------------------------------------------------------------
// Entries

interface Entry {
  heads: Line[];
  bullets: string[];
}

type Kind = 'head' | 'bullet' | 'cont';

/**
 * Groups a section's lines into entries. Each line is a heading line of an entry, a bullet, or the
 * rest of the bullet above it. A new entry starts at a heading line once the current entry has
 * bullets, or when it brings a second set of dates.
 */
function entries(lines: Line[], geo: boolean): Entry[] {
  const margin = geo && lines.length ? Math.min(...lines.map((l) => l.x)) : 0;
  const maxRight = geo && lines.length ? Math.max(...lines.map((l) => l.right)) : 0;
  const fullAt = maxRight - Math.max((maxRight - margin) * 0.13, 24);

  const out: Entry[] = [];
  let cur: Entry | null = null;
  let prev: { line: Line; kind: Kind } | null = null;

  for (const line of lines) {
    const dated = Boolean(splitDates(line.raw).end);
    const indented = geo && line.x > margin + 6;
    let kind: Kind;
    if (line.glyph) kind = 'bullet';
    else if (prev && prev.kind !== 'head' && !dated && continues(line, prev.line, geo, fullAt, margin))
      kind = 'cont';
    else if (indented && !dated) kind = 'bullet';
    else kind = 'head';

    if (kind === 'cont' && cur?.bullets.length) {
      const last = cur.bullets.length - 1;
      cur.bullets[last] = joinWrapped(cur.bullets[last] ?? '', line.text);
    } else if (kind !== 'head' && cur) {
      cur.bullets.push(line.text);
    } else if (kind !== 'head') {
      cur = { heads: [], bullets: [line.text] };
      out.push(cur);
    } else {
      const hasDates = cur?.heads.some((h) => splitDates(h.raw).end) ?? false;
      const startNew =
        !cur ||
        cur.bullets.length > 0 ||
        (dated && hasDates) ||
        (cur.heads.length >= 2 && hasDates && sameStyleAsFirst(line, cur, geo));
      if (startNew || !cur) {
        cur = { heads: [line], bullets: [] };
        out.push(cur);
      } else cur.heads.push(line);
    }
    prev = { line, kind };
  }
  return out;
}

/** The rest of the bullet above: it wrapped at the right margin, or it starts mid-sentence. */
function continues(line: Line, prev: Line, geo: boolean, fullAt: number, margin: number) {
  if (startsLower(line.text)) return true;
  if (!geo) return false;
  const prevFull = prev.right >= fullAt && !/[.!?]$/.test(prev.text);
  return prevFull && line.x > margin + 4;
}

/** A third heading line styled like the entry's first one starts the next entry. */
function sameStyleAsFirst(line: Line, cur: Entry, geo: boolean) {
  const first = cur.heads[0];
  if (!first) return false;
  if (geo) return line.bold && first.bold;
  return splitLocation(line.raw) !== null && line.raw.includes('\t');
}

const joinWrapped = (a: string, b: string) =>
  a.endsWith('-') && /^[a-z]/.test(b) ? a.slice(0, -1) + b : `${a} ${b}`;

const linkOf = (lines: Line[]) =>
  lines.flatMap((l) => l.links).find((k) => /^https?:/i.test(k.url))?.url ??
  lines
    .map((l) => /\b(?:https?:\/\/)?(?:www\.)?(?:github\.com|gitlab\.com)\/[\w./-]+/i.exec(l.text)?.[0])
    .find(Boolean) ??
  '';

function toExperience(e: Entry): Experience {
  const out: Experience = {
    id: newId('exp'),
    role: '',
    company: '',
    location: '',
    start: '',
    end: '',
    bullets: [],
  };
  const parsed = e.heads.map((h) => splitDates(h.raw));
  const datedAt = parsed.findIndex((p) => p.end);
  const dated = parsed[datedAt];
  if (dated) {
    out.start = dated.start;
    out.end = dated.end;
  }
  const texts = parsed.map((p) => {
    const loc = splitLocation(p.rest);
    return { text: flat(loc ? loc.rest : p.rest), location: loc?.location ?? '' };
  });
  out.location = texts.find((t) => t.location)?.location ?? '';
  const named = texts.filter((t) => t.text);
  if (datedAt > 0 && named.length >= 2) {
    // "Company  City" above "Role  Dates".
    out.company = named[0]?.text ?? '';
    out.role = named[1]?.text ?? '';
  } else {
    const [role, company] = splitRole(named[0]?.text ?? '');
    out.role = role;
    out.company = company || (named[1]?.text ?? '');
    if (company && named[1]) out.bullets.push(named[1].text);
  }
  const loc = splitLocation(out.company);
  if (loc?.rest && !out.location) {
    out.company = loc.rest;
    out.location = loc.location;
  }
  out.bullets.push(...named.slice(2).map((t) => t.text), ...e.bullets);
  return out;
}

function toProject(e: Entry): Project {
  const out: Project = {
    id: newId('prj'),
    name: '',
    tech: '',
    start: '',
    end: '',
    link: linkOf(e.heads),
    bullets: [],
  };
  const [first, ...more] = e.heads;
  if (first) {
    const d = splitDates(first.raw);
    out.start = d.start;
    out.end = d.end;
    const [name, tech] = splitProject(flat(d.rest));
    out.name = name;
    out.tech = tech;
  }
  for (const h of more) {
    const d = splitDates(h.raw);
    if (!out.end && d.end) {
      out.start = d.start;
      out.end = d.end;
    }
    const t = flat(d.rest).replace(/^(tech(nologies)?|stack|tools|built with)\s*:\s*/i, '');
    if (!t || (out.link && normalizeUrl(t) === normalizeUrl(out.link))) continue;
    if (!out.tech && t.length < 90 && !/[.!?]$/.test(t)) out.tech = t;
    else out.bullets.push(t);
  }
  // A project name that is itself a link ("github.com/me/app") reads better as its last part.
  if (/github\.com|gitlab\.com/i.test(out.name)) {
    out.link ||= out.name;
    out.name = out.name.split('/').filter(Boolean).pop() ?? out.name;
  }
  out.bullets.push(...e.bullets);
  return out;
}

function toEducation(e: Entry): Education {
  const out: Education = {
    id: newId('edu'),
    school: '',
    location: '',
    degree: '',
    start: '',
    end: '',
    details: '',
  };
  const details: string[] = [];
  for (const h of e.heads) {
    const d = splitDates(h.raw);
    if (d.end && !out.end) {
      out.start = d.start;
      out.end = d.end;
    }
    const loc = splitLocation(d.rest);
    const text = flat(loc ? loc.rest : d.rest);
    if (loc?.location && !out.location) out.location = loc.location;
    if (!text) continue;
    if (!out.school) {
      // "University, BSc Computer Science" or "University – BSc …" on one line.
      const both = /^(.*?)\s*(?:,|–|—|\||\s-\s)\s*(.*)$/.exec(text);
      if (both?.[1] && both[2] && DEGREE.test(both[2]) && !DEGREE.test(both[1])) {
        out.school = both[1];
        out.degree = both[2];
      } else out.school = text;
    } else if (!out.degree) out.degree = text;
    else details.push(text);
  }
  out.details = [...details, ...e.bullets].join(' ');
  return out;
}

// ---------------------------------------------------------------------------------------------
// Skills

/** "Label: items" lines become groups; lines without a label join one "Skills" group. */
function readSkills(lines: Line[], geo: boolean): SkillGroup[] {
  const groups: SkillGroup[] = [];
  let open: SkillGroup | null = null;
  let labelled: SkillGroup | null = null;
  const margin = geo && lines.length ? Math.min(...lines.map((l) => l.x)) : 0;
  for (const line of lines) {
    const m = /^([^:]{2,32}):\s*(.*)$/.exec(line.text);
    if (m?.[1] && !/https?$/i.test(m[1])) {
      labelled = { id: newId('skl'), label: m[1].trim(), items: (m[2] ?? '').trim() };
      groups.push(labelled);
      open = null;
      continue;
    }
    const wrapped =
      labelled !== null &&
      (startsLower(line.text) || labelled.items.endsWith(',') || (geo && line.x > margin + 4));
    if (labelled && wrapped) {
      labelled.items = joinItems(labelled.items, line.text);
      continue;
    }
    labelled = null;
    if (!open) {
      open = { id: newId('skl'), label: groups.length ? 'Other' : 'Skills', items: '' };
      groups.push(open);
    }
    open.items = joinItems(open.items, line.text);
  }
  return groups.filter((g) => g.items);
}

const joinItems = (a: string, b: string) => {
  if (!a) return b;
  if (a.endsWith(',')) return `${a} ${b}`;
  return `${a}, ${b}`;
};
