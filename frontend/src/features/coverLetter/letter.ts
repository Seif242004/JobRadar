import { headlineOf, highlightsFor } from '@/features/coldEmail/draft';
import { firstWord, opensWithVerb, pastOf, verbFirst } from '@/features/resume/coach/wording';
import type { Resume } from '@/features/resume/model';
import { asWritten, cleanTitle, skillsFor, type JobForTailoring } from '@/features/resume/tailor';

/**
 * A cover letter for one job, put together from the person's own CV lines: who they are and what they want,
 * two or three things they did that fit the job, the skills it asks for that the CV shows, and a close. The
 * same rules as the cold email: confident and short, the role by its name, nothing the CV does not say.
 */

const MAX_LINES = 3;
const article = (word: string) => (/^[aeiou]/i.test(word) ? 'an' : 'a');

/** "Built an API" as it reads after "I"; null for a line that does not open with what the person did. */
function afterI(line: string): string | null {
  const text = line.trim().replace(/^[-•*–]\s*/, '');
  // "Lead weekly labs" is as right after "I" as "Led weekly labs".
  const verb = firstWord(text);
  const opens = opensWithVerb(text) || (pastOf(verb) !== null && !verb.endsWith('ing'));
  const reworded = opens ? null : verbFirst(text);
  const did = opens ? text : reworded?.sure ? reworded.text : null;
  if (!did) return null;
  const lowered = /^\p{Lu}\p{Ll}/u.test(did) ? did.charAt(0).toLowerCase() + did.slice(1) : did;
  return lowered.replace(/[.;,\s]+$/, '');
}

export const listed = (words: string[]) =>
  words.length < 3 ? words.join(' and ') : `${words.slice(0, -1).join(', ')} and ${words.at(-1) ?? ''}`;

/** The lines that fit the job best, as sentences; two about the same place are not introduced twice. */
export function deeds(resume: Resume, job: JobForTailoring): string[] {
  const out: string[] = [];
  let place = '';
  let run = 0;
  for (const { text, where } of highlightsFor(resume, job, 12)) {
    if (out.length === MAX_LINES) break;
    const did = afterI(text);
    if (!did) continue;
    run = where && where === place ? run + 1 : 0;
    // "There" only reads right straight after the place it means, and only once.
    const start = !where
      ? 'I'
      : run === 0
        ? `${where}, I`
        : run > 1
          ? 'I also'
          : where.startsWith('In my')
            ? 'In that project, I also'
            : 'There, I also';
    out.push(`${start} ${did}.`);
    place = where;
  }
  return out;
}

export function letterFor(resume: Resume, job: JobForTailoring, why = '', now = new Date()): string {
  const role = cleanTitle(job.title) || job.title.trim();
  const company = job.company.trim();
  const who = headlineOf(resume, now);
  const skills = skillsFor(resume, job)
    .have.slice(0, 4)
    .map((k) => asWritten(k, job.text || job.title));
  const reason = why.trim().replace(/\s+/g, ' ');
  return [
    company ? `Dear ${company} hiring team,` : 'Dear hiring team,',
    `I am applying for the ${role} position${company ? ` at ${company}` : ''}.${who ? ` I am ${article(who)} ${who}.` : ''}`,
    deeds(resume, job).join(' '),
    skills.length ? `I work with ${listed(skills)}, which this role asks for.` : '',
    reason && (/[.!?]$/.test(reason) ? reason : `${reason}.`),
    `My CV is attached. I would welcome a conversation about what I can do for ${company ? 'your team' : 'the team'}.`,
    `Kind regards,\n${resume.name.trim()}`.trim(),
  ]
    .filter(Boolean)
    .join('\n\n');
}

export const wordCount = (text: string) => text.split(/\s+/).filter(Boolean).length;
