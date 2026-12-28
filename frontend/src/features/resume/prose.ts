/**
 * Reads what a person wrote about themselves in sentences ("I worked at Coast Pumps as a trainee from July 2024
 * to December 2024, where I …") into the parts of a CV. Only words that stand in the text are used, and a
 * sentence that fits no part comes back whole, so nothing is lost and nothing is made up.
 */

export interface ProseCv {
  jobs: { role: string; company: string; start: string; end: string; bullets: string[] }[];
  schools: { school: string; degree: string; start: string; end: string; details: string }[];
  skills: string[];
  languages: string[];
  /** What was said besides, in the order it was said. */
  rest: string[];
}

const NAME = "\\p{Lu}[\\p{L}\\d&.'’-]*[\\p{L}\\d]";
const ORG = `${NAME}(?:\\s+(?:(?:and|of|for|&)\\s+)?${NAME})*`;
const STOP = 'from|since|in|during|for|where|at|with|and|until|till|to';
const JOB = `[\\p{L}/-]+(?:\\s+(?!(?:${STOP})\\b)[\\p{L}/-]+){0,4}`;
const MONTH =
  '(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?';
const DATE = `(?:(?:${MONTH}|summer|winter|spring|autumn)\\s+(?:of\\s+)?\\d{4}|\\d{1,2}/\\d{4}|(?:19|20)\\d{2})`;

const AT_AS = new RegExp(
  `\\b(?:worked|working|work|trained|interned)\\s+(?:at|in|for|with)\\s+(?:the\\s+)?(${ORG})\\s+as\\s+(?:an?\\s+|the\\s+)?(${JOB})`,
  'u',
);
const AS_AT = new RegExp(
  `\\b(?:worked|working|work|trained|interned|am|was)\\s+(?:as\\s+)?(?:an?\\s+|the\\s+)(${JOB})\\s+(?:at|in|for|with)\\s+(?:the\\s+)?(${ORG})`,
  'u',
);
const TRAINING = new RegExp(
  `\\b((?:(?:summer|field|practical|industrial|professional)\\s+)?(?:training|internship))\\s+(?:at|in|with)\\s+(?:the\\s+)?(${ORG})`,
  'u',
);
const RANGE = new RegExp(`(${DATE})\\s*(?:to|until|till|[-–—])\\s*(${DATE}|present|now|today)`, 'i');
const SINCE = new RegExp(`\\bsince\\s+(${DATE})`, 'i');
const DURING = new RegExp(`\\b(?:in|during|on)\\s+(${DATE})`, 'i');
const DID =
  /,?\s*\b(?:where|and there|and)\s+(I\s+(?:was|am|used|did|helped|\p{L}+ed|made|wrote|led|built)\b.+)$/u;

const SCHOOL = /universit|college|institut|academy|school|faculty/i;
const STUDY = new RegExp(
  `\\b(?:graduated?|graduating|studied|studying|study|student)\\b.*?\\b(?:from|at|in|of)\\s+(?:the\\s+)?(${ORG}(?:,\\s+${ORG})?)`,
  'u',
);
const DEGREE =
  /\b((?:bachelor|master|diploma|b\.?sc|b\.?a|m\.?sc|b\.?eng|b\.?com|mba)\b[^,.;]*?)(?=\s+(?:from|at|in\s+\d{4})\b|[,;]|\.?$)/i;
const GRADE = /\bwith\s+(?:an?\s+)?(?:grade|gpa)\s+(?:of\s+|:\s*)?([\w./+ -]{1,20}?)(?=[,.;]|$)/i;

const CAN =
  /^I\s+(?:also\s+)?(?:know|can use|use|can work (?:with|on)|am (?:good|skilled|experienced) (?:at|in|with)|have (?:(?:a|very)\s+)?(?:good\s+)?(?:experience|knowledge|skills?)\s+(?:with|in|of|on))\s+(.+?)\.?$/i;
const SPEAK = /^I\s+(?:can\s+|also\s+)?speak\s+(.+?)\.?$/i;

const listOf = (s: string) =>
  s
    .split(/\s*,\s*(?:and\s+)?|\s+and\s+|\s*&\s*/)
    .map((x) => x.trim())
    .filter(Boolean);
const capital = (s: string) => s.replace(/^\p{Ll}/u, (c) => c.toUpperCase());
/** "good English" → "English (good)". */
const language = (s: string) => {
  const m = /^((?:very )?(?:good|fluent|native|excellent|basic|some|intermediate))\s+(\p{Lu}\p{L}+)$/iu.exec(
    s,
  );
  return m ? `${m[2] ?? ''} (${(m[1] ?? '').toLowerCase()})` : capital(s);
};

/** A text's sentences. "Co." and "Dr." end no sentence. */
export const sentencesOf = (text: string) =>
  text
    .split(/(?<=(?:\p{L}{4,}|\d|\))[.!?])\s+(?=\p{Lu})/u)
    .map((s) => s.trim())
    .filter(Boolean);

function datesOf(s: string) {
  const range = RANGE.exec(s);
  if (range)
    return {
      start: range[1] ?? '',
      end: /^\D+$/.test(range[2] ?? '') ? 'Present' : (range[2] ?? ''),
    };
  const since = SINCE.exec(s);
  if (since) return { start: since[1] ?? '', end: 'Present' };
  return { start: '', end: DURING.exec(s)?.[1] ?? '' };
}

export function readProse(paragraphs: string[]): ProseCv {
  const out: ProseCv = { jobs: [], schools: [], skills: [], languages: [], rest: [] };
  for (const s of paragraphs.flatMap(sentencesOf)) {
    const can = CAN.exec(s);
    const speak = SPEAK.exec(s);
    if (speak?.[1]) out.languages.push(...listOf(speak[1]).map(language));
    else if (can?.[1]) out.skills.push(...listOf(can[1]).map(capital));
    else if (!job(s, out) && !school(s, out)) out.rest.push(s);
  }
  return out;
}

function job(s: string, out: ProseCv): boolean {
  const atAs = AT_AS.exec(s);
  const asAt = atAs ? null : AS_AT.exec(s);
  const training = atAs || asAt ? null : TRAINING.exec(s);
  const role = atAs?.[2] ?? asAt?.[1] ?? training?.[1];
  const company = (atAs?.[1] ?? asAt?.[2] ?? training?.[2])?.replace(/\.$/, '');
  if (!role || !company || SCHOOL.test(company)) return false;
  // "worked in July 2024" names no company.
  if (new RegExp(`^${DATE}`, 'i').test(company)) return false;
  const did = DID.exec(s)?.[1]?.replace(/\.$/, '');
  out.jobs.push({
    role: capital(role),
    company,
    ...datesOf(s),
    bullets: did ? [did] : [],
  });
  return true;
}

function school(s: string, out: ProseCv): boolean {
  const m = STUDY.exec(s);
  const name = m?.[1];
  if (!m || !name || !SCHOOL.test(name)) return false;
  const grade = GRADE.exec(s)?.[1]?.trim();
  out.schools.push({
    school: name,
    degree: capital(DEGREE.exec(s)?.[1]?.trim() ?? ''),
    ...datesOf(s),
    details: grade ? `Grade: ${capital(grade)}` : '',
  });
  // "I am a mechanical engineer graduated from …" says who they are, too.
  const before = s
    .slice(0, m.index)
    .trim()
    .replace(/[,\s]+(?:who|and|I)?$/i, '');
  if (before.split(' ').length > 3 && !DEGREE.test(before)) out.rest.push(`${before}.`);
  return true;
}
