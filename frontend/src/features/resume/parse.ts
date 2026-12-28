import { spell } from './coach/wording';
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
import { readProse, sentencesOf } from './prose';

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
  /** The words a line opens with in bold, when the rest of it is not: "**Audit Intern** Lotus Audit". */
  strong?: string;
  /** Hyperlinks on the line: the text they cover and where they point. */
  links?: { text: string; url: string }[];
}

type SectionKind = 'contact' | 'summary' | 'education' | 'experience' | 'projects' | 'skills' | 'other';

/** "Skills and Tools" and "Skills & Tools" alike. */
const names = (...list: string[]) =>
  new RegExp(`^(?:${list.join('|').replaceAll(' & ', ' (?:and|&) ')})$`, 'i');

const HEADINGS: [SectionKind, RegExp][] = [
  [
    'contact',
    names('contact', 'contact (?:info|information|details)', 'personal (?:info|information|details|data)'),
  ],
  [
    'education',
    names(
      'education',
      'academics',
      '(?:academic|educational) (?:background|qualifications?|history|education)',
      'qualifications',
      'education & (?:training|qualifications)',
    ),
  ],
  [
    'experience',
    names(
      '(?:work|professional|relevant|technical|research|internship|industry|teaching|engineering|practical|training) experience',
      '(?:work|professional) experience & (?:internships?|trainings?)',
      'experiences?',
      'employment(?: history)?',
      '(?:work|career) history',
      'professional background',
      'internships?',
      'internships? & (?:trainings?|experience)',
      'trainings? & internships?',
      '(?:summer|practical|professional|field|industrial) (?:trainings?|internships?)',
      'leadership(?: & (?:activities|involvement))?',
      '(?:student |university )?activities',
      'volunteering',
      'volunteer(?:ing)? (?:experience|work|activities)',
      'extra-?curriculars?(?: activities)?',
      'positions',
    ),
  ],
  [
    'projects',
    names(
      '(?:personal|academic|selected|technical|side|software|key|notable|university|course|engineering|graduation) projects?',
      'projects?',
      'projects & research',
      'research projects',
    ),
  ],
  [
    'skills',
    names(
      '(?:technical |computer |software |digital |it |soft |personal |professional |interpersonal |hard |key |core |top )?skills',
      'skills & (?:interests|tools|technologies|abilities|competencies)',
      '(?:technologies|tools)(?: & (?:technologies|tools|software))?',
      '(?:core )?competencies',
      'tech stack',
      'programming languages',
      '(?:technical|areas of) expertise',
    ),
  ],
  [
    'summary',
    names(
      '(?:professional |career |personal |executive )?(?:summary|profile)',
      '(?:career )?objective',
      'personal statement',
      'about(?: me)?',
    ),
  ],
  [
    'other',
    names(
      'awards',
      'honou?rs(?: & awards)?',
      'awards & (?:honou?rs|achievements|certifications)',
      'achievements',
      '(?:professional )?(?:certifications?|certificates)',
      'licenses(?: & certifications)?',
      '(?:training )?(?:courses|trainings?|workshops)(?: & (?:courses|trainings?|workshops|certifications?|certificates))?',
      '(?:certifications?|certificates) & (?:courses|trainings?|workshops|awards)',
      'professional (?:development|courses)',
      'publications',
      'languages?(?: skills)?',
      'interests',
      'hobbies',
      'references',
      '(?:relevant )?coursework',
      'memberships',
    ),
  ],
];

// Whole names or their short forms: "Marketing 2026" does not start with a month.
const MONTH =
  '\\b(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\b\\.?';
const SEASON = '(?:spring|summer|fall|autumn|winter)';
const DATE = `(?:(?:${MONTH}|${SEASON})\\s*\\d{4}|(?:\\d{1,2}[/.])?\\d{1,2}[/.]\\d{4}|\\d{4})`;
const END = `(?:${DATE}|present|current|now|today|ongoing)`;
const NOTE = '(?:\\s*\\((?:expected|anticipated|planned)\\))?';
/** LinkedIn writes how long a job took after its dates: "(1 year 3 months)". */
const LENGTH = '(?:\\s*[·•|(,]\\s*(?:\\d+\\s*(?:years?|yrs?|months?|mos?)\\s*)+\\)?)?';
const RANGE_AT_END = new RegExp(
  `(${DATE})\\s*(?:[-–—]|to|until)\\s*(${END}${NOTE})${LENGTH}\\s*\\)?\\s*$`,
  'i',
);
const DATES_IN_BRACKETS = new RegExp(
  `\\s*\\(\\s*(${DATE})\\s*(?:[-–—]|to|until)\\s*(${END}${NOTE})\\s*\\)`,
  'i',
);
/** "Jul 2026 – Present   Accountant": dates in a column of their own, before what they belong to. */
const DATES_FIRST = new RegExp(
  `^((?:${DATE})\\s*(?:[-–—]|to|until)\\s*(?:${END}${NOTE})(?=\\t|\\s*[|·•]\\s|\\s+(?:\\p{Lu}|\\d+th\\s))|(?:${DATE})(?=\\t|\\s*[|·•]\\s))\\s*[|:·•]?\\s*((?:\\p{L}|\\d+th\\s).*)$`,
  'iu',
);
const SINGLE_AT_END = new RegExp(
  `(?:^|[\\s(|,–—-])((?:(?:expected|graduated|graduating|since|from|class of)\\s+)?${END}${NOTE})\\s*\\)?\\s*$`,
  'i',
);
/** Marks a line of a list starts with. Word draws some from symbol fonts, which come out as U+F0xx. */
const BULLET =
  /^\s*(?:[•●▪◦‣∙·○■□➢➤➔►▸*✓✔✗✦★☆❖◆◇»\uF000-\uF0FF]\uFE0F?\s*)+|^\s*(?:[–-]|o)\s+(?=\S)|^\s*\(?\d{1,2}\s?[.)–-]\s*(?=\p{L}{2})/u;
const EMAIL = /[\w.+-]+@[\w-]+(?:\.[\w-]+)+/;
const PHONE = /\(?\+?\(?\d[\d\s().-]{7,}\d/;
const BARE_URL =
  /\b(?:https?:\/\/[^\s|,;]+|(?:www\.)?(?:linkedin\.com|github\.com|gitlab\.com|behance\.net|dribbble\.com|kaggle\.com|leetcode\.com|medium\.com|[\w-]+\.(?:dev|io|me|app|ai|tech|site|page|github\.io|vercel\.app|netlify\.app))(?:\/[^\s|,;]*)?)/gi;
const DEGREE =
  /\b(b\.?\s?sc|m\.?\s?sc|b\.?\s?eng|m\.?\s?eng|b\.?a\.?|b\.?s\.?|m\.?s\.?|ph\.?d|b\.?\s?com|bba|bachell?[oe]u?r|bachl?or|licentiate|master|diploma|associate|doctor|mba|high school|a-levels?|igcse|abitur)\b/i;

/** A place to study, by its name or its initials: "Accounting" after a comma is a subject instead. */
const SCHOOL = /universit|college|institut|academy|school|faculty|polytechnic/i;

const flat = (s: string) => s.replace(/\t/g, ' ').replace(/ +/g, ' ').trim();
const present = (s: string) =>
  s
    .replace(/^(present|current|now|today|ongoing)\b/i, 'Present')
    .replace(/\s+/g, ' ')
    .trim();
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
  strong: string;
  links: { text: string; url: string }[];
}

/** The heading text with small caps and letter spacing undone: "E DUCATION" → "EDUCATION". */
function headingVariants(text: string): string[] {
  // "Experiance" is still the experience section.
  const t = spell(flat(text))
    .replace(/^[^\p{L}]+|[^\p{L})]+$/gu, '')
    .trim();
  if (!t || t.length > 48) return [];
  return [
    t,
    t.replace(/\b(\p{Lu})\s(?=\p{Lu}{2,})/gu, '$1'),
    /^(\p{L}\s)+\p{L}$/u.test(t) ? t.replace(/\s/g, '') : t,
  ];
}

/** A heading that is exactly one of the usual names ("Experience", "Technical Skills"). */
export function headingOf(text: string): SectionKind | null {
  for (const v of headingVariants(text)) for (const [kind, re] of HEADINGS) if (re.test(v)) return kind;
  return null;
}

/** The section a free-form heading is about, from a word in it ("AI & Machine Learning Projects"). */
const KEYWORDS: [SectionKind, RegExp][] = [
  ['experience', /\b(experience|employment|work history|internships?|positions)\b/i],
  ['projects', /\bprojects?\b/i],
  ['education', /\b(education|academic background|qualifications)\b/i],
  ['skills', /\b(skills|technologies|tech stack|toolkit|competencies)\b/i],
  ['summary', /\b(summary|profile|about me|objective)\b/i],
];
function keywordKind(text: string): SectionKind | null {
  for (const v of headingVariants(text)) for (const [kind, re] of KEYWORDS) if (re.test(v)) return kind;
  return null;
}

const isCaps = (text: string) => {
  const letters = text.replace(/[^\p{L}]/gu, '');
  return letters.length >= 3 && letters === letters.toUpperCase();
};

/** Short enough, and shaped like a title rather than a sentence or an entry. */
const headingShaped = (l: Line) =>
  !l.glyph &&
  !l.raw.includes('\t') &&
  l.text.length <= 48 &&
  l.text.split(' ').length <= 6 &&
  !/[.:;,]$/.test(l.text) &&
  !/\d{3}/.test(l.text) &&
  !EMAIL.test(l.text) &&
  l.links.length === 0;

/**
 * Finds the section headings. Lines named like a usual heading count first; their look (size,
 * capitals, weight, indent) then picks out the CV's other headings, such as "AI & Machine Learning
 * Projects" or "Languages", so no section is lost or read as part of the one above it.
 */
function findHeadings(lines: Line[], geo: boolean): (SectionKind | null)[] {
  const bodySize = (() => {
    const s = lines.map((l) => l.size).sort((a, b) => a - b);
    return s[Math.floor(s.length / 2)] ?? 0;
  })();
  // A heading may be decorated ("★ Experience :"), but a skill in a list ("✔ Leadership") is none.
  const exact = lines.map((l) =>
    // "skills." is how a wrapped sentence ends.
    (l.glyph && !(geo && (l.bold || l.size > bodySize + 0.5))) || /^\p{Ll}.*\.$/u.test(l.text)
      ? null
      : headingOf(l.raw),
  );
  const known = lines.filter((_, i) => exact[i]);
  const firstKnown = exact.findIndex(Boolean);
  const sizes = known.map((l) => l.size).sort((a, b) => a - b);
  const style = known.length
    ? {
        size: sizes[Math.floor(sizes.length / 2)] ?? 0,
        caps: known.every((l) => isCaps(l.text)),
        bold: known.every((l) => l.bold),
        x: Math.min(...known.map((l) => l.x)),
      }
    : null;
  const strong = known.filter((l) => l.bold).length > known.length * 0.7;
  return lines.map((l, i) => {
    const hit = exact[i];
    // "Achievements:" set like plain text belongs to the job above it.
    if (hit && geo && strong && !l.bold && LABEL_ONLY.test(l.text) && l.size < (style?.size ?? 0) - 0.4)
      return null;
    if (hit) return hit;
    if (!headingShaped(l)) return null;
    const topic = keywordKind(l.raw);
    if (geo && style) {
      const looks =
        Math.abs(l.size - style.size) <= 0.6 &&
        (!style.caps || isCaps(l.text)) &&
        (!style.bold || l.bold) &&
        Math.abs(l.x - style.x) <= 3;
      if (!looks) return null;
      if (topic) return topic;
      return i > firstKnown ? 'other' : null;
    }
    if (geo) return topic && (isCaps(l.text) || (l.bold && l.size > bodySize + 0.5)) ? topic : null;
    // Plain text: a free-form heading must be in capitals and name its topic.
    return topic && isCaps(l.text) && (!style || style.caps) ? topic : null;
  });
}

/** "AI & MACHINE LEARNING PROJECTS" → "AI & Machine Learning Projects": acronyms stay in capitals. */
function tidyHeading(text: string): string {
  const own = flat(text).replace(/^[^\p{L}]+|[^\p{L})]+$/gu, '');
  const t = own.replace(/\b(\p{Lu})\s(?=\p{Lu}{2,})/gu, '$1') || flat(text);
  if (!isCaps(t)) return t;
  const small = /^(and|or|of|in|on|at|to|for|the|a|an|&)$/i;
  return t
    .toLowerCase()
    .split(' ')
    .map((w, i) => {
      const plain = w.replace(/[^\p{L}]/gu, '');
      if (i > 0 && small.test(plain)) return w;
      if (plain.length > 0 && plain.length <= 2 && !small.test(plain) && plain !== 'me')
        return w.toUpperCase();
      return w.replace(/\p{L}/u, (c) => c.toUpperCase());
    })
    .join(' ');
}

const DEFAULT_HEADINGS: Record<string, string> = {
  summary: 'Summary',
  education: 'Education',
  experience: 'Experience',
  projects: 'Projects',
  skills: 'Technical Skills',
};

/** Splits "Title<TAB>Jun 2025 – Present" into the text and its dates. Only dates at the end count. */
function splitDates(raw: string): { rest: string; start: string; end: string } {
  const tryPart = (part: string) => {
    const range = RANGE_AT_END.exec(part);
    if (range) return { index: range.index, start: range[1] ?? '', end: present(range[2] ?? '') };
    const single = SINGLE_AT_END.exec(part);
    if (single?.[1]) {
      const at = part.length - single[0].length + single[0].indexOf(single[1]);
      // A bare year needs a gap or a separator before it, so "Windows 2000" stays text.
      if (at > 0 || part.trim() === single[1]) return { index: at, start: '', end: present(single[1]) };
    }
    return null;
  };
  const whole = tryPart(raw);
  if (whole) return { rest: trimSep(raw.slice(0, whole.index)), start: whole.start, end: whole.end };
  // "Mansoura Institute (2021 - 2025), GPA 3.1"
  const inner = DATES_IN_BRACKETS.exec(raw);
  if (inner)
    return {
      rest: raw.slice(0, inner.index) + raw.slice(inner.index + inner[0].length),
      start: inner[1] ?? '',
      end: present(inner[2] ?? ''),
    };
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

const trimSep = (s: string) => s.replace(/[\s|,·–—(/-]+$/, '').trim();

/** "Role · Company" / "Role, Company" / "Role at Company" / "Role | Company" / "Role — Company". */
function splitRole(s: string): [string, string] {
  const m =
    /^(.*?)\s+·\s+(.*)$/.exec(s) ??
    /^(.*?)\s+(?:at|@|\||—|–|-|\/)\s+(.*)$/i.exec(s) ??
    /^(.*?),\s+(.*)$/.exec(s);
  return m ? [(m[1] ?? '').trim(), (m[2] ?? '').trim()] : [s.trim(), ''];
}

/** Words a job's title holds and a company's name hardly ever does. */
const JOB =
  /\b(?:intern|trainee|engineer|developer|programmer|analyst|accountant|auditor|assistant|specialist|coordinator|manager|officer|representative|agent|associate|consultant|designer|teacher|instructor|tutor|technician|supervisor|executive|administrator|cashier|receptionist|bookkeeper|operator|planner|buyer|editor|copywriter|photographer|barista|waiter)\b|\bvolunteer$/i;
const FIRM =
  /\b(?:co|company|ltd|inc|llc|corp|corporation|group|bank|holding|solutions|systems|services|industries|agency|studio|traders|trading|factory|hospital|hotels?|university|school)\b/i;
/** "Coral Software — Backend Intern" and "Backend Intern — Coral Software" are the same job. */
const rightWay = (role: string, company: string): [string, string] =>
  company && JOB.test(company) && !FIRM.test(company) && !JOB.test(role) ? [company, role] : [role, company];

const CORPORATE = /^(inc|llc|ltd|limited|co|corp|corporation|gmbh|plc|s\.?a\.?e?|ag|bv|llp|pvt)\.?$/i;
/** Places of two or more words that could pass for a team name. */
const PLACE =
  /^(new york( city)?|san (francisco|jose|diego)|los angeles|las vegas|hong kong|abu dhabi|saudi arabia|united (states|kingdom|arab emirates)|new delhi|kuala lumpur|cape town|tel aviv|sao paulo|são paulo|buenos aires|mexico city|new zealand|south africa|el gouna|sharm el sheikh|6th of october|new cairo|north coast|bay area|greater \w+ area)$/i;
const TEAMISH = /\b(team|department|dept|division|group|unit|squad|tribe|office|lab|labs|chapter)\b|&/i;

/** "Orbit Telecom, Network Automation Team" → company and team. A place or "Inc." stays with the company. */
function splitTeam(company: string): [string, string] {
  const m = /^(.+),\s+([^,]+)$/.exec(company);
  const name = m?.[1]?.trim() ?? '';
  const rest = m?.[2]?.trim() ?? '';
  if (!name || !rest || CORPORATE.test(rest)) return [company, ''];
  if (looksLikeLocation(rest) || PLACE.test(rest)) return [company, ''];
  // One word after the comma is usually a city ("Acme, Cairo"); a team takes more words.
  if (!TEAMISH.test(rest) && (rest.split(' ').length < 2 || !/^\p{Lu}/u.test(rest))) return [company, ''];
  return [name, rest];
}

/** What kind of project, written after it: "Academic Project", "Personal Project, Live". */
const PROJECT_KIND =
  /(?:^|\s[|·–—-]\s|\s{2,}|\s\()((?:academic|personal|university|course|class|team|group|side|freelance|hackathon|capstone|graduation|bachelor'?s?|master'?s?|thesis|research|open[- ]source|client|internship|competition|school)\s+project(?:,\s*[\w ]{2,20})?)\)?\s*$/i;

/** "Name · React, Node" / "Name | React, Node" / "Name – React, Node" → name and tech. */
function splitProject(s: string): [string, string] {
  // A dot or bar between parts is the CV's own separator, so a dash inside the name stays.
  const dot = /^(.*?)\s+[·|]\s+(.*)$/.exec(s);
  if (dot) return [(dot[1] ?? '').trim(), (dot[2] ?? '').trim()];
  const m = /^(.*?)\s*(?:[|–—:]|\s-\s)\s*(.*)$/.exec(s);
  return m ? [(m[1] ?? '').trim(), (m[2] ?? '').trim()] : [s.trim(), ''];
}

const looksLikeLocation = (s: string) => {
  const t = s.trim();
  return (
    t.length < 40 &&
    !DEGREE.test(t) &&
    // "Computer Science, Ain Shams University" is no place, but "College Station, TX" is.
    !/universit|institut|academy/i.test(t) &&
    !SCHOOL.test(t.split(',').pop() ?? '') &&
    (/^(?:\p{Lu}|\d+th )[\p{L}.' -]+,\s*[\p{Lu}][\p{L}.' -]+$/u.test(t) ||
      /^(remote|hybrid|on-?site)$/i.test(t))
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
  // "Giza, Egypt · Hybrid"
  const how = /^(.+?)\s+[·|(-]\s*(?:remote|hybrid|on-?site)\)?$/i.exec(text);
  if (how?.[1] && (looksLikeLocation(how[1]) || CITY.test(how[1]))) return { rest: '', location: text };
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
  const bare = cleaned.replace(BULLET, '');
  // Read as if they stood at the end of the line, where most CVs have them.
  const raw = glyph
    ? bare
    : bare
        // "2.1 Support Agent": a number of the outline, not of the person's.
        .replace(/^\d{1,2}(?:\.\d{1,2}){1,2}\.?\s+(?=\p{Lu}\p{Ll})/u, '')
        // "07–08/2023" runs from July to August 2023.
        .replace(/^(\d{1,2})\s*[–-]\s*(\d{1,2})\/(\d{4})(?=\t)/, '$1/$3 – $2/$3')
        .replace(DATES_FIRST, '$2\t$1');
  return {
    raw,
    text: flat(raw),
    glyph,
    x: l.textX ?? l.x ?? 0,
    right: l.right ?? 0,
    size: l.size ?? 0,
    bold: l.bold ?? false,
    strong: flat(l.strong ?? ''),
    links: (l.links ?? []).filter((k) => /^(https?:|mailto:)/i.test(k.url)),
  };
}

/**
 * The lines with the person's name first. In a CV with a side column (LinkedIn's "Save to PDF"), that column
 * is read first, and the name, by far the largest words on the page, comes in the middle: its block moves up.
 */
function nameFirst(lines: Line[]): Line[] {
  const sizes = lines.map((l) => l.size).sort((a, b) => b - a);
  const largest = sizes[0] ?? 0;
  const at = lines.findIndex((l) => l.size === largest);
  const name = lines[at];
  const next = sizes.find((size) => size < largest - 0.5) ?? largest;
  if (!name || at < 4 || largest < next * 1.25) return lines;
  if (headingOf(name.raw) || name.text.split(' ').length > 5 || /\d/.test(name.text)) return lines;
  // Something has to come before it that is a section: a first page's title can stand under a photo.
  if (!lines.slice(0, at).some((l) => headingOf(l.raw))) return lines;
  // The main column first: what someone did says more than the side column's lists.
  return [...lines.slice(at), ...lines.slice(0, at)];
}

/** "Phone number: … Email address: … Address: …" in one row, as Europass writes them, cut at each label. */
const LABELS =
  /\s+((?:date of birth|place of birth|nationality|gender|phone(?: number)?|mobile|e-?mail(?: address)?|address|website|linkedin|whatsapp messenger)\s*:)/gi;
/** "Name<tab>Karim Adel": a table of personal data, as many CVs open with. */
const CELL =
  /^((?:full )?name|address|city|mobile(?: number| no\.?)?|phone(?: number| no\.?)?|tel(?:ephone)?|e-?mail(?: address)?|date of birth|birth ?date|nationality|gender|marital status|military status|religion)\s*:?\s*\t\s*:?\s*/i;
const labelsApart = (l: Line): Line => {
  const raw = l.raw.replace(CELL, '$1: ').replace(LABELS, '\t$1');
  return raw === l.raw ? l : { ...l, raw, text: flat(raw) };
};

export function parseResumeText(input: (string | ResumeLine)[]): Resume {
  const all = nameFirst(input.map(toLine).filter((l) => l.text));
  const geo = input.some(
    (l) => typeof l !== 'string' && typeof l.x === 'number' && typeof l.right === 'number',
  );

  // Split into the header (before the first heading) and sections.
  const kinds = findHeadings(all, geo);
  const header: Line[] = [];
  const sections: { kind: SectionKind; heading: string; lines: Line[] }[] = [];
  all.forEach((line, i) => {
    const kind = kinds[i];
    if (kind) sections.push({ kind, heading: line.raw, lines: [] });
    else if (sections.length) sections[sections.length - 1]?.lines.push(line);
    else header.push(line);
  });
  for (const s of sections) if (s.kind === 'contact') header.push(...s.lines);

  const r = emptyResume();
  r.origin = 'pdf';
  // With no heading anywhere, the top of the page ends with the last line that says how to reach the person.
  const contacts = header.slice(0, 8).findLastIndex((l) => EMAIL.test(l.text) || PHONE.test(l.text));
  const body = sections.length || contacts < 0 ? [] : header.splice(contacts + 1);
  readHeader(r, header.map(labelsApart), all);
  if (body.length) readUntitled(r, body, geo);
  const seen = new Set<string>();
  for (const s of sections) {
    if (s.kind === 'contact') continue;
    // A second section of the same kind ("Leadership" after "Experience") is kept as written.
    if (s.kind === 'other' || seen.has(s.kind)) {
      const extra = { id: newId('sec'), heading: tidyHeading(s.heading), text: readBlock(s.lines, geo) };
      if (!extra.text) continue;
      r.extra.push(extra);
      r.order.push(extra.id);
      continue;
    }
    seen.add(s.kind);
    r.order.push(s.kind);
    const title = tidyHeading(s.heading);
    if (title.toLowerCase() !== (DEFAULT_HEADINGS[s.kind] ?? '').toLowerCase()) r.headings[s.kind] = title;
    if (s.kind === 'summary') r.summary = readBlock(s.lines, geo, true);
    else if (s.kind === 'skills') r.skills.push(...readSkills(s.lines, geo));
    else {
      for (const entry of entries(s.lines, geo)) {
        if (s.kind === 'education') r.education.push(toEducation(entry));
        else if (s.kind === 'experience') r.experience.push(toExperience(entry));
        else r.projects.push(...eachProject(entry).map(toProject));
      }
    }
  }
  for (const e of r.experience) if (e.bullets.length === 0) e.bullets.push('');
  for (const p of r.projects) if (p.bullets.length === 0) p.bullets.push('');
  return r;
}

/**
 * A section JobRadar keeps as text (the summary, Languages, Awards …): wrapped lines are joined,
 * and each paragraph, bullet and row stays on its own line, tabs included, so it reads as on the page.
 */
function readBlock(lines: Line[], geo: boolean, prose = false): string {
  const margin = geo && lines.length ? Math.min(...lines.map((l) => l.x)) : 0;
  const maxRight = geo && lines.length ? Math.max(...lines.map((l) => l.right)) : 0;
  const fullAt = maxRight - Math.max((maxRight - margin) * 0.13, 24);
  const out: string[] = [];
  let prev: Line | null = null;
  for (const line of lines) {
    const last = out.length - 1;
    const wrapped =
      prev !== null &&
      !line.glyph &&
      (startsLower(line.text) ||
        (geo && line.x > margin + 4 && prev.glyph) ||
        (geo && prose && prev.right >= fullAt && !/[.!?:]$/.test(prev.text)) ||
        (!geo && prose && !/[.!?:]$/.test(prev.text)));
    if (wrapped && last >= 0) out[last] = joinWrapped(out[last] ?? '', line.raw.replace(/\t/g, ' '));
    else out.push(line.glyph ? `• ${line.raw}` : line.raw);
    prev = line;
  }
  return out.join('\n').trim();
}

// ---------------------------------------------------------------------------------------------
// Header

const TITLE_OF_PAGE = /^(?:my )?(?:curriculum vitae|c\.?v\.?|r[eé]sum[eé])$/i;
/** "Address : Nasr City" */
const LABELLED = /^([\p{L} ]{3,20}?)\s*:\s*(\S.*)$/u;
const CITY =
  /^(?:(?:new |greater )?cairo|giza|10th of ramadan(?: city)?|sadat city|new capital|obour(?: city)?|badr(?: city)?|alexandria|mansoura|tanta|zagazig|ismailia|suez|port said|damietta|assiut|asyut|minya|sohag|aswan|luxor|hurghada|fayoum|beni suef|qena|banha|shebin el kom|kafr el sheikh|damanhour|6th of october(?: city)?|sheikh zayed|nasr city|maadi|heliopolis|riyadh|jeddah|dubai|abu dhabi|doha|kuwait|amman|beirut|berlin|munich|london)$/i;

/** "Marketing Specialist" under the name, or at the start of the contact line. */
const TITLE =
  /\b(?:student|graduate|undergraduate|senior|junior|specialist|scientist|architect|designer|lead|director|expert|freelancer)\b/i;
function headlineIn(header: Line[], name: string): string {
  const at = header.findIndex(
    (l) =>
      name &&
      flat(l.text)
        .toLowerCase()
        .includes(name.toLowerCase().split(' ')[0] ?? ''),
  );
  for (const l of header.slice(at + 1, at + 4)) {
    if (LABELLED.test(l.text)) continue;
    const part = l.raw.split(/\s*[|•·\t]\s*/)[0]?.trim() ?? '';
    const fits = part.length <= 60 && part.split(' ').length <= 8 && !/[\d@]|\.$/.test(part);
    if (fits && part.toLowerCase() !== name.toLowerCase() && (JOB.test(part) || TITLE.test(part)))
      return part;
  }
  return '';
}

function readHeader(r: Resume, header: Line[], all: Line[]) {
  const text = header.map((l) => l.raw.replace(/\t/g, ' | ')).join(' | ');
  const mailto = header.flatMap((l) => l.links).find((k) => /^mailto:/i.test(k.url));
  r.email =
    mailto?.url.replace(/^mailto:/i, '').split('?')[0] ??
    EMAIL.exec(text)?.[0] ??
    EMAIL.exec(all.map((l) => l.text).join(' '))?.[0] ??
    '';

  // The name: the largest short line near the top that is not contact detail.
  const candidates = header
    .slice(0, 4)
    .filter((l) => !TITLE_OF_PAGE.test(l.text) && !LABELLED.test(l.text))
    .filter((l) => !EMAIL.test(l.text) && !/\d{3}/.test(l.text) && !/https?:|www\.|\.com/i.test(l.text))
    .filter((l) => l.text.split(' ').length <= 5 && l.text.length <= 40);
  const first = [...candidates].sort((a, b) => b.size - a.size)[0];
  // "NADINE" above "SHERIF", in letters larger than anything else.
  const second = first && header[header.indexOf(first) + 1];
  const twoLines =
    first &&
    second &&
    candidates.includes(second) &&
    first.size > 0 &&
    Math.abs(first.size - second.size) < 0.5 &&
    all.every((l) => l === first || l === second || l.size < first.size * 0.85) &&
    first.text.split(' ').length + second.text.split(' ').length <= 4;
  const nameLine = twoLines ? { text: `${first.text} ${second.text}` } : first;
  const labelled = (label: RegExp) =>
    header
      .flatMap((l) => l.raw.split('\t'))
      .map((part) => LABELLED.exec(part.trim()))
      // "Email" / "address: me@…" broken over two lines is no address.
      .find((m) => m?.[1] && label.test(m[1]) && !EMAIL.test(m[2] ?? ''))?.[2]
      ?.trim() ?? '';
  r.name = tidyName([labelled(/name$/i), nameLine?.text].find(Boolean) ?? '');

  r.headline = headlineIn(header, r.name);
  const withoutUrls = text.replace(EMAIL, ' ').replace(BARE_URL, ' ');
  const phone = withoutUrls
    .split(/\s*[|•·\t]\s*/)
    .map((part) => PHONE.exec(part)?.[0].trim() ?? '')
    .find((p) => (p.match(/\d/g)?.length ?? 0) >= 8 && !RANGE_AT_END.test(p));
  r.phone = phone ?? '';

  r.links = headerLinks(header, r.email);
  const parts = (cut: RegExp) =>
    header.flatMap((l) => l.raw.replace(BARE_URL, ' | ').split(cut)).map((p) => p.trim());
  r.location =
    [
      parts(/\s*[|•·\t]\s*|\s{2,}/).find(
        (part) => looksLikeLocation(part) && !EMAIL.test(part) && part !== r.name,
      ),
      labelled(/^(?:address|location|city|residence)$/i)
        .replace(/\s+,/g, ',')
        .replace(/\s*\((?:home|work)\)$/i, ''),
      // "name@example.com - 0100 555 0142 - Cairo"
      parts(/\s*[|•·\t]\s*|\s{2,}|\s+[-–—]\s+|,\s+/)
        .map((part) => part.replace(/^[^\p{L}\d]+/u, ''))
        .filter((part, i, own) => CITY.test(part) && own.indexOf(part) === i)
        .slice(0, 2)
        .join(', '),
      // "me@example.com 01205550144 Alexandria"
      header
        .map((l) => flat(l.raw.replace(EMAIL, ' ').replace(PHONE, ' ').replace(BARE_URL, ' ')))
        .find((part) => CITY.test(part)),
    ].find(Boolean) ?? '';
  if (CITY.test(r.location)) r.location = tidyName(r.location);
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
      const shown = flat(link.text).replace(/^[|•·–\s-]+|[|•·–\s-]+$/g, '');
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

/** "Responsibilities:" between a job and its points says nothing itself. */
const LABEL_ONLY =
  /^(?:(?:key|main|my|job)\s+)?(?:responsibilities|duties|tasks|achievements|accomplishments|description)\s*:$/i;

/**
 * Groups a section's lines into entries. Each line is a heading line of an entry, a bullet, or the
 * rest of the bullet above it. A new entry starts at a heading line once the current entry has
 * bullets, or when it brings a second set of dates.
 */
function entries(all: Line[], geo: boolean): Entry[] {
  const lines = all.filter((l) => l.glyph || !LABEL_ONLY.test(l.text));
  const margin = geo && lines.length ? Math.min(...lines.map((l) => l.x)) : 0;
  const maxRight = geo && lines.length ? Math.max(...lines.map((l) => l.right)) : 0;
  const fullAt = maxRight - Math.max((maxRight - margin) * 0.13, 24);

  const out: Entry[] = [];
  let cur: Entry | null = null;
  let prev: { line: Line; kind: Kind; told?: boolean } | null = null;
  /** Paragraphs instead of points: each sentence says one thing the person did. */
  const told = new Set<Entry>();

  for (const line of lines) {
    const dated = Boolean(splitDates(line.raw).end);
    const indented = geo && line.x > margin + 6;
    let kind: Kind;
    let says = false;
    if (line.glyph) kind = 'bullet';
    else if (
      prev &&
      prev.kind !== 'head' &&
      !dated &&
      continues(line, prev.line, geo, fullAt, prev.told ? -Infinity : margin)
    ) {
      kind = 'cont';
      says = prev.told ?? false;
    } else if (indented && (!dated || (prev?.kind === 'bullet' && Math.abs(prev.line.x - line.x) < 1)))
      kind = 'bullet';
    else if (geo && !dated && cur && (prev?.kind === 'head' || prev?.told) && tells(line, cur, fullAt)) {
      kind = 'bullet';
      says = true;
      told.add(cur);
    } else kind = 'head';

    if (kind === 'head' && prev?.kind === 'head' && cur && /[,·|&/+]$/.test(prev.line.text)) {
      // A heading line that wrapped: "Role · Company," / "Team".
      const head = cur.heads[cur.heads.length - 1];
      if (head) {
        head.raw = `${head.raw} ${line.raw}`;
        head.text = flat(head.raw);
        head.links = [...head.links, ...line.links];
      }
      prev = { line: head ?? line, kind };
      continue;
    }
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
    prev = { line, kind, told: says };
  }
  for (const e of told) e.bullets = e.bullets.flatMap(sentencesOf);
  return out;
}

/** A sentence under a job's heading, set like plain text: what the person did there, not one more heading. */
function tells(line: Line, cur: Entry, fullAt: number) {
  const dates = cur.heads.some((h) => splitDates(h.raw).end);
  if (line.bold || line.strong || line.raw.includes('\t') || line.text.split(' ').length < 4) return false;
  if (splitLocation(line.raw) || SCHOOL.test(line.text) || !(dates || cur.heads[0]?.bold)) return false;
  if (/\b(?:co|inc|ltd|corp|s\.a\.e)\.$/i.test(line.text)) return false;
  return line.right >= fullAt || /[.!]$/.test(line.text) || (dates && OPENS.test(line.text));
}

/** A line that opens with what someone did is a point of its own, also where the file only drew its dot. */
const OPENS =
  /^(?!(?:United|Limited|Advanced|Applied|Certified|Allied|Red)\b)(?:\p{Lu}\p{Ll}+ed|Built|Led|Wrote|Made|Ran|Taught|Drove|Won|Held|Kept|Sold|Grew|Cut|Took|Gave|Sent|Dealt|Set up)\s/u;
/** Ends in the middle of a sentence. */
const MID = /(?:[,&/(–-]|\b(?:and|or|with|for|of|the|an?|to|in|on|by|from|at|as|using|via|than|that))$/i;

/** The rest of the bullet above: it wrapped at the right margin, or it starts mid-sentence. */
function continues(line: Line, prev: Line, geo: boolean, fullAt: number, margin: number) {
  if (startsLower(line.text)) return true;
  if (!geo) return false;
  const prevFull =
    prev.right >= fullAt && !/[.!?]$/.test(prev.text) && !(OPENS.test(line.text) && !MID.test(prev.text));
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
    team: '',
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
  let place = '';
  const texts = parsed.map((own, i) => {
    // Only the first dates and the first place have a field; later ones stay in the text, never dropped.
    const p = { rest: i > datedAt && own.end ? (e.heads[i]?.raw ?? own.rest) : own.rest };
    p.rest = p.rest.replace(/(?<=\p{Ll}{4})\.$/u, '');
    let loc = splitLocation(p.rest);
    // "Data Trainee, Rowad Schools" on the first line is a job, whatever its shape.
    // Under a plain line, one that opens in bold is the job, so the plain one is its place.
    if (i === 0 && loc && !loc.rest && !(e.heads[1]?.strong && !e.heads[0]?.bold)) loc = null;
    if (loc && place && loc.location !== place) loc = null;
    if (loc) place = loc.location;
    return {
      text: flat(loc ? loc.rest : p.rest),
      location: loc?.location ?? '',
      line: e.heads[i],
    };
  });
  out.location = texts.find((t) => t.location)?.location ?? '';
  // "Aug 2025 – Sep 2025 | Sadat City": what shares the dates' line is the place.
  const beside = datedAt > 0 ? texts[datedAt] : undefined;
  if (beside && !out.location && CITY.test(beside.text)) {
    out.location = beside.text;
    beside.text = '';
  }
  const named = texts.filter((t) => t.text);
  let used = 1;
  if (datedAt > 0 && named.length >= 2) {
    // "Company  City" above "Role  Dates".
    [out.role, out.company] = rightWay(named[1]?.text ?? '', named[0]?.text ?? '');
    used = 2;
  } else {
    const first = named[0];
    // "**Audit Intern** Lotus Audit": bold and plain words say where one ends.
    const strong = first?.line?.strong ?? '';
    const [role, company] =
      strong && first?.text.startsWith(`${strong} `)
        ? [strong, first.text.slice(strong.length).replace(/^[\s,|·–—-]+/, '')]
        : rightWay(...splitRole(first?.text ?? ''));
    out.role = role;
    if (company) out.company = company;
    else if (named[1]) {
      out.company = named[1].text;
      used = 2;
    }
  }
  // "Coral Software, Cairo": the city goes to its own field.
  const city = /^(.+),\s+([^,]+)$/.exec(out.company);
  if (city?.[1] && city[2] && !out.location && (CITY.test(city[2]) || /^remote$/i.test(city[2]))) {
    out.company = city[1].trim();
    out.location = city[2].trim();
  }
  // "Pyramid Couriers, Cairo" under the job names a company and its city, not a place.
  const both = /^(.+),\s+([^,]+)$/.exec(out.location);
  if (!out.company && both?.[1] && both[2] && CITY.test(both[2]) && !CITY.test(both[1])) {
    out.company = both[1].trim();
    out.location = both[2].trim();
  }
  const loc = splitLocation(out.company);
  if (loc?.rest && !out.location) {
    out.company = loc.rest;
    out.location = loc.location;
  }
  [out.company, out.team] = splitTeam(out.company);
  // A short plain line under the heading names the team: "Network Automation Team".
  const next = named[used];
  if (
    next &&
    !out.team &&
    // Under dates on a line of their own comes what was done, not a team.
    (datedAt <= 0 || texts.indexOf(next) < datedAt) &&
    next.text.length <= 60 &&
    !/[.!?;]$/.test(next.text) &&
    next.text.split(' ').length <= 8 &&
    !(next.line?.bold && named[0]?.line?.bold === false)
  ) {
    out.team = next.text;
    used += 1;
  }
  out.bullets.push(...named.slice(used).map((t) => t.text), ...e.bullets);
  return out;
}

/** Takes the project kind off a heading: from its own column, or written at the end. */
function takeKind(raw: string): { rest: string; kind: string } {
  const parts = raw.split('\t');
  const last = parts[parts.length - 1]?.trim() ?? '';
  if (parts.length > 1 && last.length <= 40 && !splitDates(last).end && !/^(?:https?:|www\.)/i.test(last))
    return { rest: parts.slice(0, -1).join('\t'), kind: last };
  const m = PROJECT_KIND.exec(raw);
  if (m?.[1]) return { rest: trimSep(raw.slice(0, m.index)), kind: m[1].trim() };
  return { rest: raw, kind: '' };
}

/** "1- Library system: a website in PHP" / "2- Chat app: …": a list where each point is a project. */
function eachProject(e: Entry): Entry[] {
  const named = e.bullets.map((b) => /^([^:.]{3,60}?)\s*(?::|\s[–—-])\s+(.{8,})$/.exec(b));
  if (e.heads.length || !named.every(Boolean)) return [e];
  return named.map((m) => ({ heads: [toLine(m?.[1] ?? '')], bullets: [m?.[2] ?? ''] }));
}

function toProject(e: Entry): Project {
  const out: Project = {
    id: newId('prj'),
    name: '',
    tech: '',
    kind: '',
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
    const k = takeKind(d.rest);
    out.kind = k.kind;
    const [name, tech] = splitProject(flat(k.rest));
    out.name = name;
    out.tech = tech;
  }
  for (const h of more) {
    let d = splitDates(h.raw);
    if (d.end && out.end) d = { rest: h.raw, start: '', end: '' };
    else if (d.end) {
      out.start = d.start;
      out.end = d.end;
    }
    const k = out.kind ? { rest: d.rest, kind: '' } : takeKind(d.rest);
    if (k.kind) out.kind = k.kind;
    const t = flat(k.rest).replace(/^(tech(nologies)?|stack|tools|built with)\s*:\s*/i, '');
    if (!t || (out.link && normalizeUrl(t) === normalizeUrl(out.link))) continue;
    if (!out.tech && t.length < 90 && !/[.!?]$/.test(t)) out.tech = t;
    else out.bullets.push(t);
  }
  // A project name that is itself a link ("github.com/me/app") reads better as its last part.
  if (/^(?:https?:\/\/)?(?:www\.)?(?:github|gitlab)\.com\//i.test(out.name.trim())) {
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
  // "- BEng Mechatronics, Benha University. - Graduation year: 2026": a list instead of a heading.
  const listed = e.heads.length ? [] : e.bullets.splice(0).map((b) => b.replace(/\.$/, ''));
  const heads = [
    ...e.heads,
    ...listed.map((b) =>
      toLine(b.replace(/^(?:expected )?graduat(?:ion|ed)(?: year| date)?\s*(?::|in)?\s*(?=.*\d{4})/i, '')),
    ),
  ];
  for (const h of heads) {
    let d = splitDates(h.raw);
    // Only the first dates and the first place have a field; later ones stay in the text, never dropped.
    if (d.end && out.end) d = { rest: h.raw, start: '', end: '' };
    else if (d.end) {
      out.start = d.start;
      out.end = d.end;
    }
    let loc = splitLocation(d.rest);
    // "Coursework: Operating Systems, Databases, Computer Graphics" ends like a place, but is not one.
    if (loc && out.school && out.degree && !d.rest.includes('\t')) loc = null;
    if (loc && out.location && loc.location !== out.location) loc = null;
    if (!out.school && !out.degree && inParts(flat(d.rest), out, details)) continue;
    const text = flat(loc ? loc.rest : d.rest);
    if (loc?.location && !out.location) out.location = loc.location;
    if (!text) continue;
    const dash = /^(.*?)\s+[—–|-]\s+(.*)$/.exec(text);
    if (!out.school && dash?.[1] && dash[2] && SCHOOL.test(dash[1]) && DEGREE.test(dash[2])) {
      // "Maadi University, Cairo — BSc Computer Engineering".
      const city = /^(.+),\s+([^,]+)$/.exec(dash[1]);
      const placed = city?.[2] && CITY.test(city[2]) && !out.location;
      out.school = (placed ? city[1] : undefined) ?? dash[1];
      if (placed) out.location = city[2] ?? '';
      out.degree = dash[2];
    } else if (!out.school && h.strong && DEGREE.test(h.strong) && text.startsWith(`${h.strong} `)) {
      // "**BSc Mechatronics** Corniche University".
      out.degree = h.strong;
      out.school = text.slice(h.strong.length).replace(/^[\s,|·–—-]+/, '');
    } else if (!out.school) {
      // "University, BSc Computer Science" or "University – BSc …" on one line.
      const dot = /^(.*?)\s+·\s+(.*)$/.exec(text);
      const both = dot ?? /^(.*?)\s*(?:,|–|—|\||\s-\s)\s*(.*)$/.exec(text);
      const left = both?.[1]?.trim() ?? '';
      const right = both?.[2]?.trim() ?? '';
      if (left && right && DEGREE.test(right) && !DEGREE.test(left)) {
        out.school = left;
        out.degree = right;
      } else if (
        left &&
        right &&
        ((SCHOOL.test(right) && !SCHOOL.test(left)) ||
          (DEGREE.test(left) && (dot || /^[A-Z]{2,6}$/.test(right))))
      ) {
        // "B.Sc. Computer Engineering · Alexandria University": degree first.
        out.degree = left;
        out.school = right;
      } else out.school = text;
    } else if (!out.degree) out.degree = text;
    else details.push(text);
  }
  // "Bachelor of Commerce" on the first line and the university under it.
  if (DEGREE.test(out.school) && out.degree && !DEGREE.test(out.degree))
    [out.school, out.degree] = [out.degree, out.school];
  out.details = [...details, ...e.bullets].join(' ');
  return out;
}

/** "Bachelor of Commerce, English Section, Heliopolis Institute, 2023, Grade: Very Good": all on one line. */
function inParts(text: string, out: Education, details: string[]): boolean {
  const parts = text.split(/,\s+/);
  const degree = parts.findIndex((p) => DEGREE.test(p) && !SCHOOL.test(p));
  const school = parts.findIndex((p) => SCHOOL.test(p));
  if (parts.length < 3 || degree < 0 || school < 0) return false;
  const when = parts.findIndex((p) => splitDates(p).end && !splitDates(p).rest);
  const own = new Set([school, when]);
  // What stands right after the degree, up to the school or the dates, is part of it.
  const unit = parts.findIndex((p, i) => i > degree && i < school && /\b(?:department|dept)\b/i.test(p));
  const from = unit < 0 ? school : unit;
  const stop = [from, when, parts.length].filter((i) => i > degree).sort((x, y) => x - y)[0] ?? parts.length;
  out.school = parts.slice(from, school + 1).join(', ');
  out.degree = parts.slice(degree, stop).join(', ');
  for (let i = from; i < school; i++) own.add(i);
  for (let i = degree; i < stop; i++) own.add(i);
  if (when >= 0) {
    const d = splitDates(parts[when] ?? '');
    out.start = d.start;
    out.end = d.end;
  }
  parts.forEach((p, i) => {
    if (own.has(i)) return;
    if (!out.location && CITY.test(p)) out.location = p;
    else details.push(p);
  });
  return true;
}

// ---------------------------------------------------------------------------------------------
// A CV without headings

/** Finds the parts of a CV that names none of them: entries by their dates, the rest by what the sentences say. */
function readUntitled(r: Resume, lines: Line[], geo: boolean) {
  const loose: Line[] = [];
  // Lines on end in which someone says "I" are told, not listed.
  const runs: Line[][] = [];
  const plain = (l: Line) => !l.glyph && !splitDates(l.raw).end;
  for (const l of lines) {
    const run = runs[runs.length - 1];
    if (run?.[0] && plain(run[0]) === plain(l)) run.push(l);
    else runs.push([l]);
  }
  const listed = runs.flatMap((run) => {
    const told = run[0] && plain(run[0]) && run.some((l) => /\bI\b/.test(l.text));
    if (told) loose.push(...run);
    return told ? [] : run;
  });
  for (const e of entries(listed, geo)) {
    const heads = e.heads.map((h) => h.text).join(' ');
    const dated = e.heads.some((h) => splitDates(h.raw).end);
    if (!e.heads.length || !(dated || e.bullets.length)) {
      loose.push(...e.heads, ...e.bullets.map(toLine));
    } else if (DEGREE.test(heads) || SCHOOL.test(heads)) r.education.push(toEducation(e));
    else r.experience.push(toExperience(e));
  }
  const paragraphs = readBlock(loose, geo && loose.every((l) => l.right > 0), true).split('\n');
  const isList = (p: string) => p.split(/,\s*/).length > 2 && !/[.!?]$/.test(p) && !/\bI\b/.test(p);
  const said = readProse(paragraphs.filter((p) => p && !isList(p)));
  const skills = [...paragraphs.filter(isList), ...said.skills].join(', ');
  r.summary = said.rest.join(' ');
  for (const j of said.jobs) r.experience.push({ id: newId('exp'), team: '', location: '', ...j });
  for (const s of said.schools) r.education.push({ id: newId('edu'), location: '', ...s });
  if (skills) r.skills.push({ id: newId('skl'), label: 'Skills', items: skills });
  r.order = (['summary', 'experience', 'education', 'skills'] as const).filter((k) => r[k].length > 0);
  if (said.languages.length) {
    const extra = { id: newId('sec'), heading: 'Languages', text: said.languages.join(', ') };
    r.extra.push(extra);
    r.order.push(extra.id);
  }
}

// ---------------------------------------------------------------------------------------------
// Skills

/** "Photoshop ●●●●○": dots a system reads as rubbish, and a person as a guess. */
const RATING = /\s*[●○◉◯◐■□▪▫★☆⬤•]{2,}\s*/gu;

/** "Label: items" lines become groups; lines without a label join one "Skills" group. */
function readSkills(lines: Line[], geo: boolean): SkillGroup[] {
  const groups: SkillGroup[] = [];
  let open: SkillGroup | null = null;
  let labelled: SkillGroup | null = null;
  const margin = geo && lines.length ? Math.min(...lines.map((l) => l.x)) : 0;
  for (const read of lines) {
    const line = {
      ...read,
      text: read.text
        .replace(RATING, ' ')
        // "SQL • Python • Power BI": several to a row.
        .replace(/\s*[•●▪]\s*/g, ', ')
        .replace(/^,\s*/, '')
        .trim(),
    };
    // "Advanced<TAB>Excel, SAP": the level stands in a column of its own.
    const cells = read.glyph ? [] : read.raw.split('\t');
    if (cells.length === 2 && cells[0] && !cells[0].includes(',') && cells[1]?.includes(','))
      line.text = `${cells[0].replace(/:$/, '')}: ${cells[1]}`;
    if (!line.text) continue;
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
    // "- AutoCAD." in a list is AutoCAD.
    open.items = joinItems(open.items, line.glyph ? line.text.replace(/\.$/, '') : line.text);
  }
  return groups.filter((g) => g.items);
}

const joinItems = (a: string, b: string) => {
  if (!a) return b;
  if (a.endsWith(',')) return `${a} ${b}`;
  return `${a}, ${b}`;
};
