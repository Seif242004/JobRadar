import { coveredByAnother, extractKeywords, mentions, mentionsAny, normalize } from './keywords';
import type { CvPlan, CvPlanRequest } from '@/api/tailoring';
import { filled, resumeToText, type Resume, type SkillGroup } from './model';

/**
 * Light tailoring: the CV stays the person's own CV, fitted to one job the way recruiters and
 * career offices describe it (mirror the posting's words, put the matching skills first, aim the
 * summary at the role, lead with the most relevant work). Concretely, and nothing more:
 *
 *  1. inside each skills line, the skills the job asks for move to the front, and lines with a match
 *     move up;
 *  2. the summary names the role and company in one short sentence (an existing "Seeking ..."
 *     sentence is replaced rather than added to);
 *  3. a bullet the job cares little about may be swapped for a more relevant bullet about the SAME
 *     job or project from the Main CV, at most one per entry and three in all, never taking more lines;
 *  4. up to three skills the job asks for are added, only when the Main CV lists them.
 *
 * Nothing is invented: every word comes from one of the person's own CVs. Entries, dates, links,
 * headings and order stay as they are, and a change that looks like it adds a printed line is not made.
 * onePage.ts then sets the result on its page and makes sure that it is one. Each change is listed so the person can see exactly what differs from the original.
 */

export interface JobForTailoring {
  title: string;
  company: string;
  /** The posting's text: title, description and anything else it says. */
  text: string;
}

export type ChangeKind = 'skills' | 'summary' | 'bullet' | 'added' | 'order';

export interface TailorChange {
  kind: ChangeKind;
  /** Where on the CV: a skills line's label, "Summary", or the entry's role or project name. */
  where: string;
  before: string;
  after: string;
}

export interface Tailored {
  resume: Resume;
  changes: TailorChange[];
  /** Job keywords the tailored CV mentions. */
  matched: string[];
  /** Job keywords none of the person's CVs mention: listed for them, never written in. */
  missing: string[];
  /** Share of the job's keywords (weighted) the CV covers, before and after, 0 to 100. */
  coverageBefore: number;
  coverageAfter: number;
}

export interface Keyword {
  term: string;
  weight: number;
}

const MAX_SWAPS = 3;
/** About how many characters fit on one bullet line of a one-page CV (Letter or A4, ~10.5pt). */
const LINE_CHARS = 100;
/** Full-width lines (summary, skills) are a little wider than bullet lines, which are indented. */
const WIDE_CHARS = 115;
const linesOf = (s: string) => Math.max(1, Math.ceil(s.trim().length / LINE_CHARS));
const wideLinesOf = (s: string) => (s.trim() ? Math.ceil(s.trim().length / WIDE_CHARS) : 0);

/**
 * About how many printed lines the parts tailoring touches take: the summary, every bullet and every
 * skills line. Everything else is never changed, so comparing this before and after tells whether the
 * page grew.
 */
export function pageLines(r: Resume): number {
  const bullets = [...r.experience, ...r.projects].flatMap((e) => filled(e.bullets));
  return (
    wideLinesOf(r.summary) +
    bullets.reduce((n, b) => n + linesOf(b), 0) +
    r.skills.reduce((n, g) => n + wideLinesOf(`${g.label}: ${g.items}`), 0)
  );
}
const MAX_ADDED = 3;

/** Weighted share of the keywords a CV mentions, 0 to 100. */
export function coverage(resume: Resume, keywords: Keyword[]): number {
  if (keywords.length === 0) return 0;
  const hay = normalize(resumeToText(resume));
  const total = keywords.reduce((s, k) => s + k.weight, 0);
  const hit = keywords.filter((k) => mentionsAny(hay, k.term)).reduce((s, k) => s + k.weight, 0);
  return Math.round((100 * hit) / total);
}

export function jobKeywords(job: JobForTailoring): Keyword[] {
  return extractKeywords(`${job.title}\n${job.text}`);
}

/** A keyword as the posting wrote it ("Spring Boot", not "spring boot"), for showing to people. */
export function asWritten(term: string, text: string): string {
  const escaped = term.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  return new RegExp(escaped, 'i').exec(text)?.[0] ?? term;
}

/** The skills a job names (not plain repeated words), split by whether this CV mentions them. */
export function skillsFor(resume: Resume, job: JobForTailoring): { have: string[]; missing: string[] } {
  const hay = normalize(resumeToText(resume));
  const skills = jobKeywords(job).filter((k) => k.weight >= 2);
  const terms = skills.map((k) => k.term);
  return {
    have: terms.filter((k) => mentionsAny(hay, k)),
    missing: terms.filter((k) => !mentionsAny(hay, k) && !coveredByAnother(job.text, hay, k, terms)),
  };
}

/** How strongly one line of text speaks to the job: the weights of the job keywords it names. */
export function relevance(line: string, keywords: Keyword[]): number {
  const hay = normalize(line);
  return keywords.reduce((s, k) => s + (mentionsAny(hay, k.term) ? k.weight : 0), 0);
}

/** One-page versions ranked by how much of the job they already cover, best first. */
export function rankVersions<V extends { resume: Resume | null; kind: string }>(
  versions: V[],
  job: JobForTailoring,
): { version: V & { resume: Resume }; coverage: number }[] {
  const keywords = jobKeywords(job);
  return versions
    .filter((v): v is V & { resume: Resume } => v.kind === 'page' && v.resume !== null)
    .map((v) => ({ version: v, coverage: coverage(v.resume, keywords) }))
    .sort((a, b) => b.coverage - a.coverage);
}

// ---------------------------------------------------------------------------------------------
// Skills
// ---------------------------------------------------------------------------------------------

/** The separator a skills line uses, so it is written back the same way. */
function separatorOf(items: string): string {
  if (items.includes(';')) return '; ';
  if (items.includes(' | ')) return ' | ';
  if (items.includes('•')) return ' • ';
  return ', ';
}

/** The items of a skills line. A full stop that ends the line is dropped, so it never lands mid-list.
 * What stands in brackets belongs to its item: "Excel (Power Query, pivot tables)" is one skill. */
export function splitItems(items: string): string[] {
  return items
    .split(/\s*[;,|•]\s*(?![^()]*\))/)
    .map((s) => s.trim().replace(/\.$/, ''))
    .filter(Boolean);
}

/** True when the job asks for this skill (by its own name or a known alias). */
function jobWants(item: string, jobHay: string, keywords: Keyword[]): boolean {
  const name = item.toLowerCase().replace(/\s*\(.*\)\s*$/, '');
  if (name.length < 2) return false;
  if (mentions(jobHay, name)) return true;
  return keywords.some((k) => k.term === name || mentionsAny(normalize(item), k.term));
}

function reorderSkills(
  groups: SkillGroup[],
  jobHay: string,
  keywords: Keyword[],
  changes: TailorChange[],
): SkillGroup[] {
  const scored = groups.map((g, index) => {
    const items = splitItems(g.items);
    // A line that is one sentence rather than a list ("Fluent in Arabic and English") is left alone.
    if (items.length < 2) return { group: g, hits: 0, index };
    const wanted = items.filter((i) => jobWants(i, jobHay, keywords));
    const rest = items.filter((i) => !wanted.includes(i));
    const next = [...wanted, ...rest].join(separatorOf(g.items));
    if (wanted.length > 0 && next !== items.join(separatorOf(g.items))) {
      changes.push({ kind: 'skills', where: g.label || 'Skills', before: g.items, after: next });
      return { group: { ...g, items: next }, hits: wanted.length, index };
    }
    return { group: g, hits: wanted.length, index };
  });
  // Lines with a match move up; the rest keep their order beneath them.
  const reordered = [...scored].sort((a, b) => Number(b.hits > 0) - Number(a.hits > 0) || a.index - b.index);
  if (reordered.some((s, i) => s.index !== i)) {
    changes.push({
      kind: 'skills',
      where: 'Skills order',
      before: scored.map((s) => s.group.label || '…').join(', '),
      after: reordered.map((s) => s.group.label || '…').join(', '),
    });
  }
  return reordered.map((s) => s.group);
}

// ---------------------------------------------------------------------------------------------
// Summary
// ---------------------------------------------------------------------------------------------

/** "Backend Engineer Intern (m/f/d) - Cairo" becomes "Backend Engineer Intern". */
export function cleanTitle(title: string): string {
  return title
    .replace(/\((?:m\/w\/d|m\/f\/d|f\/m\/d|w\/m\/d|all genders?|m\/f|f\/m)\)/gi, '')
    .replace(/\s+[-–|]\s+.*$/, '')
    .replace(/\s{2,}/g, ' ')
    .trim();
}

const OBJECTIVE =
  /^(?:seeking|looking for|targeting|aspiring|eager to|interested in|currently seeking|open to)\b/i;

function retargetSummary(summary: string, job: JobForTailoring): string {
  const title = cleanTitle(job.title);
  if (!summary.trim() || !title) return summary;
  const company = job.company.trim();
  const target = company ? `Seeking the ${title} role at ${company}.` : `Seeking a ${title} role.`;
  const sentences = summary.trim().match(/[^.!?]+[.!?]+(?=\s|$)|[^.!?]+$/g) ?? [summary.trim()];
  const kept = sentences.map((s) => s.trim()).filter((s) => !OBJECTIVE.test(s));
  return [...kept, target].join(' ');
}

// ---------------------------------------------------------------------------------------------
// Bullets from Main
// ---------------------------------------------------------------------------------------------

const key = (s: string) =>
  s
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, ' ')
    .trim();

function tokens(s: string): Set<string> {
  return new Set(
    key(s)
      .split(' ')
      .filter((w) => w.length > 2),
  );
}

/** Two bullets that say mostly the same thing (most of their words shared). */
function similar(a: string, b: string): boolean {
  const ta = tokens(a);
  const tb = tokens(b);
  if (ta.size === 0 || tb.size === 0) return false;
  let shared = 0;
  for (const w of ta) if (tb.has(w)) shared += 1;
  return shared / Math.min(ta.size, tb.size) >= 0.6;
}

/**
 * Picks at most one bullet to swap in an entry: the Main CV's most relevant bullet for the same
 * entry, when it beats the entry's least relevant bullet clearly and takes no more lines than it.
 */
function bestSwap(
  bullets: string[],
  candidates: string[],
  keywords: Keyword[],
): { index: number; bullet: string } | null {
  const current = filled(bullets);
  if (current.length === 0) return null;
  const fresh = filled(candidates).filter((c) => !current.some((b) => similar(b, c)));
  if (fresh.length === 0) return null;
  let weakest = -1;
  let weakestScore = Infinity;
  bullets.forEach((b, i) => {
    if (!b.trim()) return;
    const s = relevance(b, keywords);
    // On a tie the lower bullet goes: people put their strongest lines first.
    if (s <= weakestScore) {
      weakestScore = s;
      weakest = i;
    }
  });
  const weakText = bullets[weakest] ?? '';
  const best = fresh
    .map((c) => ({ c, s: relevance(c, keywords) }))
    // Never more printed lines than the bullet it replaces, so the page does not grow.
    .filter(({ c }) => linesOf(c) <= linesOf(weakText))
    .sort((a, b) => b.s - a.s)[0];
  if (!best || best.s < weakestScore + 2) return null;
  return { index: weakest, bullet: best.c };
}

// ---------------------------------------------------------------------------------------------
// The whole pass
// ---------------------------------------------------------------------------------------------

// ---------------------------------------------------------------------------------------------
// AI plan
// ---------------------------------------------------------------------------------------------

/**
 * What the AI reads: the one CV being tailored and the job. The Main CV never goes, and nothing
 * comes back but an order of what is already there and, maybe, a summary the server has checked.
 */
export function planRequestOf(base: Resume, job: JobForTailoring): CvPlanRequest {
  return {
    job: {
      title: job.title.slice(0, 300),
      company: job.company.slice(0, 300),
      text: job.text.slice(0, 20_000),
    },
    cv: {
      summary: base.summary.trim().slice(0, 2_000),
      skills: base.skills
        .map((g) => ({ label: g.label, items: splitItems(g.items) }))
        // What the server would refuse stays home, and that part of the CV keeps its order: one long line
        // must not cost the whole answer.
        .filter(
          (g) =>
            g.items.length > 0 &&
            g.items.length <= 40 &&
            g.label.length <= 100 &&
            g.items.every((i) => i.length <= 100),
        )
        .slice(0, 12),
      entries: [
        ...base.experience.map((e) => ({
          key: `exp:${e.id}`,
          heading: [e.role, e.company].filter(Boolean).join(', ').slice(0, 300),
          bullets: filled(e.bullets),
        })),
        ...base.projects.map((p) => ({
          key: `proj:${p.id}`,
          heading: p.name.slice(0, 300),
          bullets: filled(p.bullets),
        })),
      ]
        .filter(
          (e) => e.bullets.length > 0 && e.bullets.length <= 12 && e.bullets.every((b) => b.length <= 600),
        )
        .slice(0, 20),
    },
  };
}

const sameItems = (a: string[], b: string[]) =>
  a.length === b.length && [...a].sort().join('\u0000') === [...b].sort().join('\u0000');

const isOrderOf = (order: number[], size: number) =>
  order.length === size && new Set(order).size === size && order.every((i) => i >= 0 && i < size);

/**
 * Applies the AI's order to the CV, checking it again here: a line whose items are not exactly the
 * CV's own, or an order that is not a reordering, is left as it was.
 */
function applyPlan(base: Resume, plan: CvPlan, changes: TailorChange[]): Resume {
  // Skills: match each planned line to an unused line of the CV with the same label and items.
  const used = new Set<number>();
  const planned: SkillGroup[] = [];
  for (const line of plan.skills) {
    const index = base.skills.findIndex(
      (g, i) => !used.has(i) && g.label === line.label && sameItems(splitItems(g.items), line.items),
    );
    const group = base.skills[index];
    if (index < 0 || !group) continue;
    used.add(index);
    const next = line.items.join(separatorOf(group.items));
    if (next !== splitItems(group.items).join(separatorOf(group.items))) {
      changes.push({ kind: 'skills', where: group.label || 'Skills', before: group.items, after: next });
      planned.push({ ...group, items: next });
    } else planned.push(group);
  }
  // Lines the plan did not cover (a one-item sentence, a mismatch) keep their place after the rest.
  base.skills.forEach((g, i) => !used.has(i) && planned.push(g));
  const oldOrder = base.skills.map((g) => g.label || '…').join(', ');
  const newOrder = planned.map((g) => g.label || '…').join(', ');
  if (oldOrder !== newOrder) {
    changes.push({ kind: 'skills', where: 'Skills order', before: oldOrder, after: newOrder });
  }

  const orders = new Map(plan.entries.map((e) => [e.key, e.order]));
  const reorder = (key: string, where: string, bullets: string[]): string[] => {
    const kept = filled(bullets);
    const order = orders.get(key);
    if (!order || kept.length !== bullets.length || !isOrderOf(order, bullets.length)) return bullets;
    const next = order.map((i) => bullets[i] ?? '');
    if (next[0] !== bullets[0]) {
      changes.push({ kind: 'order', where, before: bullets[0] ?? '', after: next[0] ?? '' });
    }
    return next;
  };
  return {
    ...base,
    skills: planned,
    experience: base.experience.map((e) => ({
      ...e,
      bullets: reorder(`exp:${e.id}`, e.role || e.company, e.bullets),
    })),
    projects: base.projects.map((p) => ({ ...p, bullets: reorder(`proj:${p.id}`, p.name, p.bullets) })),
  };
}

export function tailorResume(
  base: Resume,
  main: Resume | null,
  job: JobForTailoring,
  plan: CvPlan | null = null,
  /** Kinds of change to leave out, for a page that turned out too full for them. */
  skip: readonly ChangeKind[] = [],
): Tailored {
  const keywords = jobKeywords(job);
  const jobHay = normalize(`${job.title}\n${job.text}`);
  const changes: TailorChange[] = [];
  // Nothing may add a printed line: a one-page CV has to stay one page.
  const originalLines = pageLines(base);
  const fits = (r: Resume) => pageLines(r) <= originalLines;

  let out: Resume = plan
    ? applyPlan(base, plan, changes)
    : { ...base, skills: reorderSkills(base.skills, jobHay, keywords, changes) };

  // The summary, when there is one, names the target: the AI's, which the server checked against
  // the CV, or the rules' one sentence.
  const summary = plan?.summary && base.summary.trim() ? plan.summary : retargetSummary(out.summary, job);
  if (summary !== out.summary && !skip.includes('summary')) {
    const next = { ...out, summary };
    if (fits(next)) {
      changes.push({ kind: 'summary', where: 'Summary', before: out.summary, after: summary });
      out = next;
    }
  }

  if (main) {
    // Bullets: only from the same job or project in Main, so a line never moves to the wrong entry.
    let swaps = skip.includes('bullet') ? MAX_SWAPS : 0;
    const experience = out.experience.map((e) => {
      if (swaps >= MAX_SWAPS) return e;
      const twin =
        main.experience.find((m) => key(m.company) === key(e.company) && key(m.role) === key(e.role)) ??
        (main.experience.filter((m) => key(m.company) === key(e.company)).length === 1
          ? main.experience.find((m) => key(m.company) === key(e.company))
          : undefined);
      if (!twin || !key(e.company)) return e;
      const swap = bestSwap(e.bullets, twin.bullets, keywords);
      if (!swap) return e;
      swaps += 1;
      changes.push({
        kind: 'bullet',
        where: e.role || e.company,
        before: e.bullets[swap.index] ?? '',
        after: swap.bullet,
      });
      return { ...e, bullets: e.bullets.map((b, i) => (i === swap.index ? swap.bullet : b)) };
    });
    const projects = out.projects.map((p) => {
      if (swaps >= MAX_SWAPS) return p;
      const twin = main.projects.find((m) => key(m.name) === key(p.name) && key(p.name));
      if (!twin) return p;
      const swap = bestSwap(p.bullets, twin.bullets, keywords);
      if (!swap) return p;
      swaps += 1;
      changes.push({
        kind: 'bullet',
        where: p.name,
        before: p.bullets[swap.index] ?? '',
        after: swap.bullet,
      });
      return { ...p, bullets: p.bullets.map((b, i) => (i === swap.index ? swap.bullet : b)) };
    });
    // Swaps never take more lines one by one, so together they cannot either; checked all the same.
    const swapped = { ...out, experience, projects };
    if (fits(swapped)) out = swapped;
    else {
      const kept = changes.filter((c) => c.kind !== 'bullet');
      changes.length = 0;
      changes.push(...kept);
    }

    // Skills the job asks for that this CV leaves out but Main lists, added to the same skills line.
    const hay = normalize(resumeToText(out));
    const mainSkills = main.skills.flatMap((g) =>
      splitItems(g.items).map((item) => ({ label: key(g.label), item })),
    );
    let added = skip.includes('added') ? MAX_ADDED : 0;
    for (const k of keywords) {
      if (added >= MAX_ADDED) break;
      if (k.weight < 2 || mentionsAny(hay, k.term)) continue;
      const source = mainSkills.find((s) => mentionsAny(normalize(s.item), k.term));
      if (!source) continue;
      const target = out.skills.findIndex((g) => key(g.label) === source.label && key(g.label));
      if (target < 0) continue;
      const group = out.skills[target];
      if (!group) continue;
      const nextItems = [source.item, ...splitItems(group.items)].join(separatorOf(group.items));
      const next = {
        ...out,
        skills: out.skills.map((g, i) => (i === target ? { ...g, items: nextItems } : g)),
      };
      if (!fits(next)) break;
      changes.push({ kind: 'added', where: group.label || 'Skills', before: group.items, after: nextItems });
      out = next;
      added += 1;
    }
  }

  return measured({ ...out, updatedAt: base.updatedAt ?? null }, base, main, keywords, changes);
}

/** A tailored CV with what it covers of the job. */
export function measured(
  out: Resume,
  base: Resume,
  main: Resume | null,
  keywords: Keyword[],
  changes: TailorChange[],
): Tailored {
  const finalHay = normalize(resumeToText(out));
  const mainHay = main ? normalize(resumeToText(main)) : finalHay;
  return {
    resume: out,
    changes,
    matched: keywords.filter((k) => mentionsAny(finalHay, k.term)).map((k) => k.term),
    missing: keywords
      .filter((k) => k.weight === 2 && !mentionsAny(finalHay, k.term) && !mentionsAny(mainHay, k.term))
      .map((k) => k.term),
    coverageBefore: coverage(base, keywords),
    coverageAfter: coverage(out, keywords),
  };
}
