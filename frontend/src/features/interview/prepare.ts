import type { CareerField } from '@/api/common';
import { headlineOf, highlightsFor } from '@/features/coldEmail/draft';
import { mentionsAny, normalize } from '@/features/resume/keywords';
import { filled, type Resume } from '@/features/resume/model';
import { asWritten, skillsFor, type JobForTailoring } from '@/features/resume/tailor';
import { interview as t } from '@/i18n/interview';
import { fmt } from '@/i18n/fmt';
import { FIELD_QUESTIONS } from './questions';

/**
 * The questions to practise for one job, made on this device from the posting and the person's own CV:
 * about them, about the CV lines closest to the job, about the skills the job names, and about the work.
 * Nothing is written for them: each says what a good answer covers and which of their own lines to use.
 */
export type Group = 'you' | 'cv' | 'job' | 'field';

export interface Question {
  id: string;
  group: Group;
  ask: string;
  cover: string[];
}

const LINES = 3;
const SKILLS = 3;
const FIELD = 6;

const bulletsOf = (r: Resume) =>
  [...r.experience, ...r.projects].flatMap((e) => filled(e.bullets)).map((b) => b.trim());
const clip = (s: string, max = 160) =>
  s.length <= max ? s.replace(/\.$/, '') : `${s.slice(0, s.lastIndexOf(' ', max))}…`;

export function questionsFor({
  job,
  resume,
  fields,
  pay,
  now = new Date(),
}: {
  job: JobForTailoring;
  resume: Resume | null;
  fields: readonly CareerField[];
  pay?: string | null | undefined;
  now?: Date;
}): Question[] {
  const out: Question[] = [];
  const add = (group: Group, id: string, ask: string, ...cover: (string | false)[]) =>
    out.push({ id: `${group}:${id}`, group, ask, cover: cover.filter((c) => c !== false) });

  const who = resume ? headlineOf(resume, now) : '';
  add(
    'you',
    'about',
    t.you.aboutYou,
    t.you.aboutYouCover,
    who !== '' && fmt(t.you.aboutYouWho, { who: withArticle(who) }),
  );
  add(
    'you',
    'why',
    job.company.trim() ? fmt(t.you.why, { company: job.company.trim() }) : t.you.whyNoCompany,
    t.you.whyCover,
  );

  const lines = resume ? highlightsFor(resume, job, LINES).map((h) => h.text.trim()) : [];
  for (const line of lines)
    add(
      'cv',
      line.toLowerCase().slice(0, 60),
      fmt(t.cv.line, { line: clip(line) }),
      t.cv.lineCover,
      !/\d/.test(line) && t.cv.lineNumber,
    );

  if (resume) {
    const { have, missing } = skillsFor(resume, job);
    const shown = (k: string) => asWritten(k, `${job.title}\n${job.text}`);
    const bullets = bulletsOf(resume);
    // A skill in a line that is asked about anyway needs no question of its own.
    const asked = normalize(lines.join('\n'));
    for (const skill of have.filter((k) => !mentionsAny(asked, k)).slice(0, SKILLS)) {
      const line = bullets.find((b) => mentionsAny(normalize(b), skill));
      add(
        'job',
        skill,
        fmt(t.job.have, { skill: shown(skill) }),
        t.job.haveCover,
        line ? fmt(t.yourLine, { line: clip(line) }) : t.job.haveNoLine,
      );
    }
    if (missing.length > 0)
      add(
        'job',
        'missing',
        fmt(t.job.missing, { skills: listed(missing.slice(0, 3).map(shown)) }),
        t.job.missingCover,
      );
  }

  FIELD_QUESTIONS.map((f, order) => ({
    f,
    order,
    // What the title names counts for more than a word somewhere in the text.
    score: !f.when
      ? fields.includes(f.field) || namesField(job, f.field)
        ? 1.5
        : 0
      : f.when.test(job.title)
        ? 3
        : fields.includes(f.field) && f.when.test(job.text)
          ? 1
          : 0,
  }))
    .filter((x) => x.score > 0)
    .sort((a, b) => b.score - a.score || a.order - b.order)
    .slice(0, FIELD)
    .forEach(({ f }) => add('field', f.ask.toLowerCase().slice(0, 60), f.ask, f.cover));

  add('you', 'wrong', t.you.wrong, t.you.wrongCover);
  add('you', 'pay', t.you.pay, t.you.payCover, !!pay && fmt(t.you.payGiven, { pay }));
  return out;
}

/** A job whose title fits a field's own questions is in that field, whatever the person chose. */
const namesField = (job: JobForTailoring, field: CareerField) =>
  FIELD_QUESTIONS.some((f) => f.field === field && f.when?.test(job.title));

const withArticle = (who: string) => `${/^[aeiou]/i.test(who) ? 'an' : 'a'} ${who}`;
const listed = (words: string[]) =>
  words.length < 2 ? (words[0] ?? '') : `${words.slice(0, -1).join(', ')} and ${words.at(-1) ?? ''}`;

const KEY = 'jobradar.interview.v1';
const KEPT_JOBS = 20;
type Kept = [job: string, ready: string[]][];

const kept = (): Kept => {
  try {
    const value: unknown = JSON.parse(localStorage.getItem(KEY) ?? '[]');
    return Array.isArray(value)
      ? value.filter(
          (v): v is Kept[number] => Array.isArray(v) && typeof v[0] === 'string' && Array.isArray(v[1]),
        )
      : [];
  } catch {
    return [];
  }
};

/** The questions the person said they can answer, for this job, on this device. */
export const readyFor = (postingId: string): string[] => kept().find(([id]) => id === postingId)?.[1] ?? [];

export function keepReady(postingId: string, ready: string[]) {
  const rest = kept().filter(([id]) => id !== postingId);
  try {
    localStorage.setItem(KEY, JSON.stringify([[postingId, ready], ...rest].slice(0, KEPT_JOBS)));
  } catch {
    // Not kept on a full or closed store; the list still works.
  }
}
