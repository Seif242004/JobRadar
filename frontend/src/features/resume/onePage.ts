import type { CvPlan } from '@/api/tailoring';
import { filled, withRead, type Resume } from './model';
import { countPages, makePage, type CvPage, type PageOptions } from './page/makePage';
import {
  jobKeywords,
  measured,
  relevance,
  tailorResume,
  type ChangeKind,
  type JobForTailoring,
  type Keyword,
  type Tailored,
} from './tailor';
import { fitWord } from './word/fitWord';

/**
 * A tailored CV is one page, in the PDF and in the Word file. tailor.ts guesses line lengths; here the CV is
 * really set on its page and counted. When it is too long, changes that take room are undone first. Only when
 * the CV's own text is too much do lines go: the ones that say least about the job, as few as possible, and
 * every one is reported. The person's CV itself is never touched.
 */

export interface LeftOut {
  /** The job, project or section it stood under. */
  where: string;
  text: string;
}

export interface OnePage extends Tailored {
  page: CvPage;
  word: Uint8Array<ArrayBuffer>;
  leftOut: LeftOut[];
}

type Part = 'experience' | 'projects' | 'extra';
/** Something that can go: one bullet, or a whole entry or section. */
interface Cut extends LeftOut {
  part: Part;
  id: string;
  bullet: boolean;
}

/** Changes are given up in this order, the ones most likely to have added a line first. */
const UNDO: ChangeKind[][] = [[], ['added'], ['added', 'bullet'], ['added', 'bullet', 'summary']];

/** What may go, in the order it goes. Each entry keeps its strongest bullet until no other bullet is left. */
export function cutsOf(r: Resume, keywords: Keyword[]): Cut[] {
  const entries = [
    ...r.experience.map((e) => ({
      part: 'experience' as const,
      id: e.id,
      where: [e.role, e.company].filter(Boolean).join(', '),
      bullets: filled(e.bullets),
    })),
    ...r.projects.map((p) => ({
      part: 'projects' as const,
      id: p.id,
      where: p.name,
      bullets: filled(p.bullets),
    })),
  ].map((e) => ({
    ...e,
    scored: e.bullets.map((text, at) => ({ text, at, score: relevance(text, keywords) })),
  }));

  const bullets = entries.flatMap(({ part, id, where, scored }, entry) => {
    const [strongest] = [...scored].sort((a, b) => b.score - a.score || a.at - b.at);
    return scored
      .filter((b) => b !== strongest)
      .map((b) => ({ part, id, where, text: b.text, bullet: true, score: b.score, entry, at: b.at }));
  });
  // The least relevant first; between equals the lower one, since people put their best lines first.
  bullets.sort((a, b) => a.score - b.score || b.at - a.at || b.entry - a.entry);

  const whole = entries
    .map((e, i) => ({ ...e, i, score: Math.max(0, ...e.scored.map((b) => b.score)) }))
    .map(({ part, id, where, scored, score, i }) => ({
      part,
      id,
      where,
      text: [...scored].sort((a, b) => b.score - a.score || a.at - b.at)[0]?.text ?? '',
      bullet: false,
      score,
      i,
    }))
    .sort((a, b) => a.score - b.score || b.i - a.i);
  const strip = ({ part, id, where, text, bullet }: Cut): Cut => ({ part, id, where, text, bullet });
  return [
    ...bullets.map(strip),
    ...whole.filter((e) => e.part === 'projects').map(strip),
    ...r.extra
      .map((x) => ({ part: 'extra' as const, id: x.id, where: x.heading, text: x.text, bullet: false }))
      .reverse(),
    // The most relevant job stays whatever happens.
    ...whole
      .filter((e) => e.part === 'experience')
      .slice(0, -1)
      .map(strip),
  ];
}

export function without(r: Resume, cuts: Cut[]): Resume {
  const gone = (part: Part, id: string) => cuts.some((c) => c.part === part && c.id === id && !c.bullet);
  const trimmed = <T extends { id: string; bullets: string[] }>(part: Part, list: T[]) =>
    list
      .filter((e) => !gone(part, e.id))
      .map((e) => ({
        ...e,
        bullets: e.bullets.filter(
          (b) => !cuts.some((c) => c.bullet && c.part === part && c.id === e.id && c.text === b),
        ),
      }));
  return {
    ...r,
    experience: trimmed('experience', r.experience),
    projects: trimmed('projects', r.projects),
    extra: r.extra.filter((x) => !gone('extra', x.id)),
  };
}

/** The fewest of the first cuts that make it fit, then without those that turn out not to be needed. */
async function fewest(cuts: Cut[], fits: (chosen: Cut[]) => Promise<boolean>): Promise<Cut[]> {
  let low = 1;
  let high = cuts.length;
  while (low < high) {
    const middle = (low + high) >> 1;
    if (await fits(cuts.slice(0, middle))) high = middle;
    else low = middle + 1;
  }
  let chosen = cuts.slice(0, high);
  // The last cut may have been a long one that made an earlier, more relevant one unnecessary.
  for (const cut of cuts
    .slice(0, high - 1)
    .reverse()
    .slice(0, 6)) {
    const fewer = chosen.filter((c) => c !== cut);
    if (await fits(fewer)) chosen = fewer;
  }
  return chosen;
}

export async function tailorToOnePage(
  {
    base,
    main,
    job,
    plan,
    file,
  }: {
    base: Resume;
    main: Resume | null;
    job: JobForTailoring;
    plan: CvPlan | null;
    /** The uploaded file whose look the page keeps. */
    file: ArrayBuffer | null;
  },
  options: PageOptions = {},
): Promise<OnePage> {
  const pageOptions = { ...options, onePage: true };
  const onPage = (r: Resume) => withRead(r, base);
  const pdfFits = async (r: Resume) => (await countPages(onPage(r), file, pageOptions)) === 1;

  let tailored: Tailored | null = null;
  for (const skip of UNDO) {
    const next = tailorResume(base, main, job, plan, skip);
    if (await pdfFits(next.resume)) {
      tailored = next;
      break;
    }
  }
  const tooLong = tailored === null;
  // With the CV's own text too long, undoing the tailoring would not help, so it stays and lines go instead.
  const start =
    tailored ??
    tailorResume(base, main, job, plan, (await pdfFits(base)) ? ['added', 'bullet', 'summary'] : []);

  const keywords = jobKeywords(job);
  const cuts = cutsOf(start.resume, keywords);
  let chosen = tooLong ? await fewest(cuts, (c) => pdfFits(without(start.resume, c))) : [];
  // The Word file can be set tighter than most pages, so this rarely takes anything more away.
  let word = await fitWord(without(start.resume, chosen), options.get);
  if (!word.fits) {
    const rest = cuts.filter((c) => !chosen.includes(c));
    const kept = chosen;
    const more = await fewest(
      rest,
      async (c) => (await fitWord(without(start.resume, [...kept, ...c]), options.get)).fits,
    );
    chosen = [...kept, ...more];
    word = await fitWord(without(start.resume, chosen), options.get);
  }

  const resume = without(start.resume, chosen);
  // A line that went is no longer a change; a swapped-in one counts as the person's own line that it replaced.
  const goneAs = (text: string) => chosen.some((c) => c.bullet && c.text === text);
  const swapped = new Map(
    start.changes.filter((c) => c.kind === 'bullet').map((c) => [c.after, c.before] as const),
  );
  const changes = start.changes.filter((c) => !(['bullet', 'order'].includes(c.kind) && goneAs(c.after)));
  return {
    ...measured(resume, base, main, keywords, changes),
    page: await makePage(onPage(resume), file, pageOptions),
    word: word.bytes,
    leftOut: chosen.map(({ where, text }) => ({ where, text: swapped.get(text) ?? text })),
  };
}
