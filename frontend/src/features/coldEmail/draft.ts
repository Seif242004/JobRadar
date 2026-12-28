import type { ColdEmailRequest } from '@/api/tailoring';
import type { Resume } from '@/features/resume/model';
import { filled } from '@/features/resume/model';
import {
  asWritten,
  cleanTitle,
  jobKeywords,
  relevance,
  skillsFor,
  splitItems,
  type JobForTailoring,
} from '@/features/resume/tailor';

/**
 * A cold e-mail about one job, written the way the person asked for: confident and short (who they
 * are, what they can give, what they want), naming the role exactly, never "what opportunities do
 * you have", never part-time, full-time or hours, and no links. With no AI this template writes the
 * draft from the CV alone; with AI on, the server writes it under the same rules and checks it.
 */
export interface EmailDraft {
  subject: string;
  body: string;
}

/** Hosts that run job boards or applicant systems: a link there says nothing about the company's own site. */
const JOB_HOSTS = [
  'lever.co',
  'greenhouse.io',
  'workable.com',
  'recruitee.com',
  'smartrecruiters.com',
  'myworkdayjobs.com',
  'ashbyhq.com',
  'breezy.hr',
  'personio.de',
  'personio.com',
  'bamboohr.com',
  'teamtailor.com',
  'jobvite.com',
  'icims.com',
  'wuzzuf.net',
  'bayt.com',
  'linkedin.com',
  'indeed.com',
  'glassdoor.com',
  'arbeitnow.com',
  'jobicy.com',
  'remoteok.com',
  'remotive.com',
  'google.com',
  'forms.gle',
  'jsearch.com',
];

/** Mail providers: an address there says nothing about the company's own site. */
const MAIL_HOSTS = [
  'gmail.com',
  'yahoo.com',
  'hotmail.com',
  'outlook.com',
  'live.com',
  'icloud.com',
  'proton.me',
];

const onHost = (host: string, list: string[]) => list.some((h) => host === h || host.endsWith(`.${h}`));

/**
 * The company's own website, when the posting gives it away: the apply link's site when it is not a
 * job board, else the domain of a company address. Null when neither tells; the person types it.
 */
export function guessCompanySite(posting: {
  applyUrl?: string | null;
  contactEmails?: string[];
}): string | null {
  if (posting.applyUrl) {
    try {
      const url = new URL(posting.applyUrl);
      const host = url.hostname.toLowerCase();
      if (/^https?:$/.test(url.protocol) && !onHost(host, JOB_HOSTS)) {
        return `${url.protocol}//${host.replace(/^(?:careers|jobs|apply|hr)\./, '')}`;
      }
    } catch {
      // A broken link tells nothing.
    }
  }
  for (const address of posting.contactEmails ?? []) {
    const domain = address.split('@')[1]?.toLowerCase();
    if (domain && !onHost(domain, MAIL_HOSTS) && !onHost(domain, JOB_HOSTS)) return `https://${domain}`;
  }
  return null;
}

/** "Seif Tamer" becomes "Seif". */
export const firstName = (name: string) => name.trim().split(/\s+/)[0] ?? '';

const PRESENT = /\b(?:present|current|now|ongoing)\b/i;
const DEGREE_PREFIX =
  /^(?:b\.?\s?sc\.?|b\.?\s?eng\.?|b\.?\s?a\.?|b\.?\s?com\.?|bba|m\.?\s?sc\.?|mba|(?:bachelor|master)(?:'s)?(?: of (?:science|engineering|arts|commerce|business administration))?)(?![a-z])\s*(?:degree\s*)?(?:in|of|,)?\s*/i;
/** What a CV adds to the degree's name: "GPA 3.4", "(English Section)", "Very Good". */
const GRADE = /\bgpa\b|\bgrade\b|\bgood\b|excellent|hono[u]?rs|distinction|\d/i;

/** What someone studied: "Bachelor of Commerce, Accounting (English Section), Very Good" is "Accounting". */
function studyOf(degree: string): string {
  return degree
    .trim()
    .replace(DEGREE_PREFIX, '')
    .replace(/\s*\([^)]*\)/g, '')
    .split(',')
    .map((part) => part.trim())
    .filter((part) => part && !GRADE.test(part))
    .reduce((field, part) => (field ? `${field} (${part})` : part), '');
}

const MONTHS = ['jan', 'feb', 'mar', 'apr', 'may', 'jun', 'jul', 'aug', 'sep', 'oct', 'nov', 'dec'];

/** True once the end written on a degree has passed; a year alone counts from its summer. */
export function hasGraduated(end: string, now = new Date()): boolean {
  const year = /\b(?:19|20)\d{2}\b/.exec(end)?.[0];
  if (!year || /expected|present|current/i.test(end)) return false;
  const month = MONTHS.findIndex((m) => new RegExp(`\\b${m}`, 'i').test(end));
  return new Date(Number(year), (month < 0 ? 6 : month) + 1, 1) <= now;
}

/**
 * Who the person is in a few words, from the CV: the job they hold now, else what they study or
 * studied and where. Empty when the CV says neither.
 */
export function headlineOf(resume: Resume, now = new Date()): string {
  const current = resume.experience.find((e) => e.role.trim() && PRESENT.test(e.end));
  if (current) {
    // "Teaching Assistant, Computer Programming Lab": in a sentence, the role alone.
    const role = current.role.split(/,\s/)[0]?.trim() ?? '';
    return current.company.trim() ? `${role} at ${current.company.trim()}` : role;
  }
  const school = resume.education.find((e) => e.degree.trim() || e.school.trim());
  if (school) {
    const field = studyOf(school.degree);
    const [stage, from] = hasGraduated(school.end, now) ? ['graduate', 'from'] : ['student', 'at'];
    const what = !field ? stage : /student|graduate/i.test(field) ? field : `${field} ${stage}`;
    return school.school.trim() ? `${what} ${from} ${school.school.trim()}` : what;
  }
  return '';
}

/** "Built an API." stays a sentence after "I"; "API gateway for…" keeps its capitals. */
function afterI(bullet: string): string {
  const text = bullet.trim().replace(/^[-•*]\s*/, '');
  const lowered = /^[A-Z][a-z]/.test(text) ? text.charAt(0).toLowerCase() + text.slice(1) : text;
  return /[.!?]$/.test(lowered) ? lowered : `${lowered}.`;
}

const article = (word: string) => (/^[aeiou]/i.test(word) ? 'an' : 'a');

interface Highlight {
  text: string;
  where: string;
}

const name = (project: string) => project.split(/\s+[·•|]\s+/)[0]?.trim() ?? '';

/** The CV's bullets that speak most to the job, best first. */
export function highlightsFor(resume: Resume, job: JobForTailoring, max = 8): Highlight[] {
  const keywords = jobKeywords(job);
  const all: (Highlight & { score: number; order: number })[] = [];
  let order = 0;
  for (const e of resume.experience) {
    for (const b of filled(e.bullets)) {
      all.push({
        text: b,
        where: e.company.trim() ? `At ${e.company.trim()}` : '',
        score: relevance(b, keywords),
        order: order++,
      });
    }
  }
  for (const p of resume.projects) {
    for (const b of filled(p.bullets)) {
      all.push({
        text: b,
        // "Parcel Tracker · Java, Docker": the name alone.
        where: name(p.name) ? `In my ${name(p.name)} project` : '',
        score: relevance(b, keywords),
        order: order++,
      });
    }
  }
  return all
    .sort((a, b) => b.score - a.score || a.order - b.order)
    .slice(0, max)
    .map(({ text, where }) => ({ text, where }));
}

export function subjectFor(job: JobForTailoring): string {
  const role = cleanTitle(job.title) || job.title.trim();
  return job.company.trim() ? `${role} role at ${job.company.trim()}` : `${role} role`;
}

/** The draft written from the CV alone, for when there is no AI or the person keeps it off. */
export function templateDraft(resume: Resume, job: JobForTailoring): EmailDraft {
  const role = cleanTitle(job.title) || job.title.trim();
  const company = job.company.trim();
  const first = firstName(resume.name);
  const headline = headlineOf(resume);

  const who = first
    ? headline
      ? `I'm ${first}, ${article(headline)} ${headline}, and I would like to be considered for the ${role} position.`
      : `I'm ${first}, and I would like to be considered for the ${role} position.`
    : `I would like to be considered for the ${role} position.`;

  const skills = skillsFor(resume, job)
    .have.slice(0, 2)
    .map((k) => asWritten(k, job.text || job.title));
  const lines: string[] = [];
  if (skills.length === 2) lines.push(`I work with ${skills[0]} and ${skills[1]}, which this role asks for.`);
  else if (skills.length === 1) lines.push(`I work with ${skills[0]}, which this role asks for.`);
  const best = highlightsFor(resume, job, 1)[0];
  if (best)
    lines.push(best.where ? `${best.where}, I ${afterI(best.text)}` : `Recently, I ${afterI(best.text)}`);

  const body = [
    company ? `Hi ${company} team,` : 'Hi,',
    who,
    lines.join(' '),
    'My CV is attached. I would welcome a short call to see whether I could help your team.',
    first ? `Best regards,\n${first}` : 'Best regards,',
  ]
    .filter(Boolean)
    .join('\n\n');
  return { subject: subjectFor(job), body };
}

/** What the server's writer reads: one one-page CV (never the Main CV), the job and the site's note. */
export function coldEmailRequestOf(
  resume: Resume,
  job: JobForTailoring,
  companyNote: string | null,
): ColdEmailRequest {
  return {
    job: { title: job.title, company: job.company, text: job.text.slice(0, 20_000) },
    sender: {
      name: resume.name.trim(),
      headline: headlineOf(resume),
      summary: resume.summary.trim().slice(0, 2_000),
      skills: resume.skills.flatMap((g) => splitItems(g.items)).slice(0, 60),
      highlights: highlightsFor(resume, job).map((h) => h.text.slice(0, 600)),
    },
    company: companyNote ? { note: companyNote.slice(0, 600) } : null,
  };
}

/** A mailto: link that opens the person's own mail app with the draft filled in. */
export function mailtoOf(to: string, draft: EmailDraft): string {
  const params = new URLSearchParams({ subject: draft.subject, body: draft.body });
  // Mail apps read "+" literally, so spaces are written as %20.
  return `mailto:${encodeURIComponent(to.trim()).replace(/%40/g, '@')}?${params.toString().replace(/\+/g, '%20')}`;
}
