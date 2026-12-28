import { emptyDraft, mentionedWork, withEntry, type EntryDraft } from './newEntry';
import { review as t } from '@/i18n/review';
import { fmt } from '@/i18n/fmt';
import {
  dateRange,
  filled,
  newId,
  resumeToText,
  sectionOrder,
  type Resume,
  contentOf,
  headingOf,
} from '../model';
import { skillsNamed } from '../keywords';
import { sameEndings, slips } from './slips';
import {
  ODD_CHARS,
  PRONOUNS,
  capital,
  firstWord,
  opensWithVerb,
  pastOf,
  spell,
  spellSkills,
  inSentence,
  inTitle,
  splitLine,
  tighten,
  verbFirst,
  withoutCliches,
  withoutOdd,
  withoutSoft,
} from './wording';

/**
 * Rates a CV out of 100 and says what each lost point is for. Every finding names its place and its cost,
 * and carries a way to win the points back: a new wording to accept, a number to fill in, a date to add.
 * The score is 100 minus the costs, so it only rises when the CV itself gets better.
 */

/** What each check can cost. They add up to 100. */
export const POINTS = {
  contact: 10,
  links: 3,
  sections: 12,
  bulletCount: 8,
  bulletLength: 8,
  quantified: 13,
  actionVerbs: 10,
  pronouns: 3,
  dates: 8,
  length: 6,
  characters: 3,
  spelling: 5,
  filler: 5,
  personal: 2,
  layout: 4,
} as const;
export type CheckId = keyof typeof POINTS;

type EntryList = 'experience' | 'projects';
type DatedList = EntryList | 'education';

export type Target =
  | { at: 'bullet'; list: EntryList; id: string; i: number }
  | { at: 'addBullet'; list: EntryList; id: string }
  | { at: 'contact'; field: 'name' | 'email' | 'phone' | 'location' }
  /** With `i`, the link that stands there; without, a new one. */
  | { at: 'link'; i?: number }
  | { at: 'dates'; list: DatedList; id: string }
  | { at: 'order'; list: DatedList }
  | { at: 'field'; list: DatedList; id: string; field: string }
  | { at: 'summary' }
  | { at: 'skill'; id: string }
  | { at: 'addSkills' }
  | { at: 'extra'; id: string }
  | { at: 'drop'; text: string }
  | { at: 'section'; key: string }
  | { at: 'addEntry'; kind: EntryDraft['kind'] }
  | { at: 'heading'; key: string }
  | { at: 'capitals' }
  | { at: 'stops' }
  | { at: 'look' };

export type How =
  /** A new wording. `safe` ones only correct; the others change what is said and need a look. */
  | { kind: 'swap'; after: string; safe: boolean }
  /** Several wordings of which the person knows the true one. */
  | { kind: 'choose'; options: string[] }
  /** The same line with room for a number only the person has. */
  | { kind: 'number'; options: { label: string; before: string; after: string }[] }
  | { kind: 'write'; label: string; placeholder: string; start?: string; long?: boolean }
  | { kind: 'dates' }
  /** One press; nothing to read or type. */
  | { kind: 'act'; label: string; safe: boolean }
  /** Questions that become a new job, project or place of study. */
  | { kind: 'entry'; start: EntryDraft }
  /** Work for the editor: a missing section. */
  | { kind: 'edit' };

export interface Reason {
  check: CheckId;
  /** Points it takes off the score. */
  cost: number;
  title: string;
  why: string;
}
export interface Finding extends Reason {
  id: string;
  /** Everything one change settles; the finding's own check and cost first. `cost` is their sum. */
  reasons: Reason[];
  /** Where in the CV: "Experience, Intern at Orbit". */
  place: string;
  before: string;
  target: Target;
  how: How;
  skipped: boolean;
}

export interface Review {
  score: number;
  /** Most costly first. */
  findings: Finding[];
  /** What each check has left of its points. */
  left: Record<CheckId, number>;
  words: number;
  bullets: number;
}

const NUMBER =
  /(\d|%|\b(?:one|two|three|four|five|six|seven|eight|nine|ten|twelve|fifteen|twenty|thirty|fifty|hundreds?|thousands?|millions?|dozens?|half|twice|double[ds]?|halved|tripled)\b)/i;
const WEAK = /^(?:i\s+)?(?:helped|assisted|worked on|participated|involved|was involved|took part)\b/i;
const PERSONAL: [RegExp, string][] = [
  // A label like "Date of birth" says it all; "age" or "born in" needs something after it.
  [/\b(?:date of birth|birth ?date|d\.o\.b\b)|\b(?:dob|born (?:on|in)|age)\s*[:\-–]/i, t.personal.birth],
  [/\bmarital status\b|\b(?:married|single)\b(?=\s*[:\-–|,]|\s*$)/i, t.personal.marital],
  [/\b(?:religion|muslim|christian|coptic)\b/i, t.personal.religion],
  [/\b(?:national id|id number|passport (?:no|number))\b/i, t.personal.id],
];
const REFERENCES = /^references?(?: are)? available (?:up)?on request\.?$/i;

const clip = (s: string, n = 48) => (s.length > n ? `${s.slice(0, n - 1).trimEnd()}…` : s);

const LISTS = ['experience', 'projects'] as const;
interface Line {
  text: string;
  list: EntryList;
  id: string;
  i: number;
  place: string;
}

/** The first of these that is not empty. */
const firstOf = (...texts: (string | undefined)[]) => texts.map((x) => x?.trim()).find(Boolean) ?? '';

const entryName = (r: Resume, list: DatedList, id: string): string => {
  if (list === 'experience') {
    const e = r.experience.find((x) => x.id === id);
    return firstOf(
      [e?.role, e?.company]
        .map((x) => x?.trim())
        .filter(Boolean)
        .join(', '),
      t.anEntry,
    );
  }
  if (list === 'projects') return firstOf(r.projects.find((x) => x.id === id)?.name, t.anEntry);
  const e = r.education.find((x) => x.id === id);
  return firstOf(e?.school, e?.degree, t.anEntry);
};
const placeOf = (r: Resume, list: DatedList, id: string) =>
  fmt(t.place, { section: capital(headingOf(r, list).toLowerCase()), entry: clip(entryName(r, list, id)) });

const linesOf = (r: Resume): Line[] =>
  LISTS.flatMap((list) =>
    r[list].flatMap((e) =>
      e.bullets.flatMap((text, i) =>
        text.trim() ? [{ text: text.trim(), list, id: e.id, i, place: placeOf(r, list, e.id) }] : [],
      ),
    ),
  );

/** Fixes a line as far as rules can. `sure` is false when the person must check what it now says. */
function reword(text: string): { text: string; sure: boolean } {
  const clean = tighten(spell(withoutOdd(text)));
  const verb = verbFirst(clean);
  const from = verb ?? { text: capital(clean), sure: true };
  return { text: from.text, sure: from.sure };
}

export function review(r: Resume): Review {
  const findings: Finding[] = [];
  const skipped = new Set(r.skipped);
  const add = (f: Omit<Finding, 'id' | 'skipped' | 'before' | 'reasons'> & { before?: string }) => {
    if (f.cost < 0.005) return;
    const id = `${f.check}|${JSON.stringify(f.target)}|${f.before ?? ''}`.slice(0, 220);
    const reason = { check: f.check, cost: f.cost, title: f.title, why: f.why };
    // One new wording often settles several things: it is shown, and accepted, once.
    const twin = findings.find(
      (x) =>
        x.how.kind === 'swap' &&
        f.how.kind === 'swap' &&
        x.how.after === f.how.after &&
        JSON.stringify(x.target) === JSON.stringify(f.target),
    );
    if (twin?.how.kind === 'swap' && f.how.kind === 'swap') {
      twin.reasons.push(reason);
      twin.cost += f.cost;
      twin.how = { ...twin.how, safe: twin.how.safe && f.how.safe };
      return;
    }
    // One job or project settles everything that is missing without any.
    const same = findings.find(
      (x) => x.target.at === 'addEntry' && JSON.stringify(x.target) === JSON.stringify(f.target),
    );
    if (same) {
      same.reasons.push(reason);
      same.cost += f.cost;
      return;
    }
    findings.push({ before: '', ...f, reasons: [reason], id, skipped: skipped.has(id) });
  };

  contact(r, add);
  sections(r, add);
  const lines = linesOf(r);
  bullets(r, lines, add, skipped);
  dates(r, add);
  texts(r, lines, add);
  capitals(r, add);
  for (const s of slips(r, (list, id) => placeOf(r, list, id), capital(headingOf(r, 'skills').toLowerCase())))
    add(s);
  personal(r, add);

  const words = resumeToText(r).split(/\s+/).filter(Boolean).length;
  if (words < 250 || words > 750) {
    const share = words < 250 ? 1 - words / 250 : Math.min(1, (words - 750) / 500);
    // The first job or project with room for another line.
    const roomy = LISTS.flatMap((list) =>
      r[list].map((e) => ({ list, id: e.id, n: filled(e.bullets).length })),
    ).find((e) => e.n > 0 && e.n < 5);
    const oldest = [...lines].reverse().find((l) => !NUMBER.test(l.text));
    add({
      check: 'length',
      cost: POINTS.length * share,
      title: words < 250 ? t.thin.title : t.long.title,
      why: fmt(words < 250 ? t.thin.why : t.long.why, { n: words }),
      place: words > 750 && oldest ? oldest.place : t.wholeCv,
      ...(words > 750 && oldest
        ? {
            before: oldest.text,
            target: { at: 'bullet', list: oldest.list, id: oldest.id, i: oldest.i },
            how: { kind: 'act', label: t.long.act, safe: false },
          }
        : words < 250 && roomy
          ? {
              place: placeOf(r, roomy.list, roomy.id),
              target: { at: 'addBullet', list: roomy.list, id: roomy.id },
              how: { kind: 'write', label: t.count.label, placeholder: t.count.placeholder, long: true },
            }
          : lines.length === 0 && r.experience.length + r.projects.length === 0
            ? newWork(r)
            : { target: { at: 'section', key: 'experience' }, how: { kind: 'edit' } }),
    });
  }
  layout(r, add);

  const reasons = findings.flatMap((f) => f.reasons);
  const left = Object.fromEntries(
    Object.entries(POINTS).map(([id, points]) => [
      id,
      Math.max(0, points - reasons.filter((x) => x.check === id).reduce((s, x) => s + x.cost, 0)),
    ]),
  ) as Record<CheckId, number>;
  const total = Object.values(left).reduce((s, n) => s + n, 0);
  return {
    // 100 is only for a CV with nothing left to fix.
    score: findings.length === 0 ? 100 : Math.max(0, Math.min(99, Math.round(total))),
    findings: findings.sort((a, b) => b.cost - a.cost),
    left,
    words,
    bullets: lines.length,
  };
}

type Add = (f: Omit<Finding, 'id' | 'skipped' | 'before' | 'reasons'> & { before?: string }) => void;

function contact(r: Resume, add: Add) {
  const each = POINTS.contact / 4;
  const ok = {
    name: Boolean(r.name.trim()),
    email: /^\S+@\S+\.\S+$/.test(r.email.trim()),
    phone: r.phone.replace(/\D/g, '').length >= 6,
    location: Boolean(r.location.trim()),
  };
  for (const field of ['name', 'email', 'phone', 'location'] as const) {
    if (ok[field]) continue;
    const words = t.contact[field];
    add({
      check: 'contact',
      cost: each,
      title: words.title,
      why: words.why,
      place: t.top,
      before: r[field],
      target: { at: 'contact', field },
      how: { kind: 'write', label: words.label, placeholder: words.placeholder, start: r[field] },
    });
  }
  const profile = r.links.some((l) =>
    /linkedin|github|gitlab|portfolio|behance|dribbble|kaggle|\.dev|\.io|\.me/i.test(`${l.label} ${l.url}`),
  );
  if (!profile)
    add({
      check: 'links',
      cost: POINTS.links,
      title: t.link.title,
      why: t.link.why,
      place: t.top,
      target: { at: 'link' },
      how: { kind: 'write', label: t.link.label, placeholder: t.link.placeholder },
    });
}

const SOME = '(?:an?|the|my|some|one|private|local|big|small|well-known|\\s)*';
const VAGUE = new RegExp(
  `^${SOME}\\s*(?:company|factory|store|shop|bank|office|firm|organi[sz]ation|clinic|school)$`,
  'i',
);
const VAGUE_AT = new RegExp(`[\\s,–-]+(?:in|at|for|with)\\s+${VAGUE.source.slice(1)}`, 'i');
const OWN_WORK =
  /\b(?:freelanc\w*|self.?employed|volunteer\w*|independent|private (?:tutor|lessons)|own business|founder)\b/i;

/** The questions that start an Experience section, from what the CV already says where it says something. */
const newWork = (r: Resume): { target: Target; how: How } => ({
  target: { at: 'addEntry', kind: 'work' },
  how: { kind: 'entry', start: mentionedWork(r) ?? emptyDraft('work') },
});

function sections(r: Resume, add: Add) {
  const each = POINTS.sections / 3;
  const missing = (words: { title: string; why: string }, fix: { target: Target; how: How }) =>
    add({ check: 'sections', cost: each, title: words.title, why: words.why, place: t.wholeCv, ...fix });
  if (r.education.length === 0)
    missing(t.missing.education, {
      target: { at: 'addEntry', kind: 'education' },
      how: { kind: 'entry', start: emptyDraft('education') },
    });
  if (r.experience.length + r.projects.length === 0) missing(t.missing.experience, newWork(r));
  // "Trainee in a company" cannot be checked by anyone, so it counts for little.
  for (const e of r.experience) {
    const named = e.company.trim() && !VAGUE.test(e.company.trim());
    if (named || OWN_WORK.test(`${e.role} ${e.company}`)) continue;
    add({
      check: 'sections',
      cost: each / r.experience.length,
      title: t.missing.employer.title,
      why: t.missing.employer.why,
      place: placeOf(r, 'experience', e.id),
      before: [e.role, e.company].filter(Boolean).join(', '),
      target: { at: 'field', list: 'experience', id: e.id, field: 'company' },
      how: { kind: 'write', label: t.missing.employer.label, placeholder: t.missing.employer.placeholder },
    });
  }
  if (r.skills.every((s) => !s.items.trim())) {
    // Only what the CV already names: nothing is added that the person did not write.
    const seen = skillsNamed(resumeToText(r));
    const named = seen.length >= 3 ? spell(seen.join(', ')) : '';
    add({
      check: 'sections',
      cost: each,
      title: t.missing.skills.title,
      why: named ? t.missing.skills.seen : t.missing.skills.why,
      place: t.wholeCv,
      target: { at: 'addSkills' },
      how: named
        ? { kind: 'swap', after: named, safe: false }
        : {
            kind: 'write',
            label: t.missing.skills.label,
            placeholder: t.missing.skills.placeholder,
            long: true,
          },
    });
  }
}

function bullets(r: Resume, lines: Line[], add: Add, skipped: Set<string>) {
  const entries = LISTS.flatMap((list) =>
    r[list].map((e) => ({ list, id: e.id, n: filled(e.bullets).length })),
  );
  const n = lines.length;

  // How many lines each job has.
  for (const e of entries) {
    if (e.n >= 2 && e.n <= 5) continue;
    const place = placeOf(r, e.list, e.id);
    const cost = POINTS.bulletCount / entries.length;
    if (e.n < 2) {
      add({
        check: 'bulletCount',
        cost,
        title: e.n === 0 ? t.count.none : t.count.one,
        why: t.count.fewWhy,
        place,
        target: { at: 'addBullet', list: e.list, id: e.id },
        how: { kind: 'write', label: t.count.label, placeholder: t.count.placeholder, long: true },
      });
    } else {
      const own = lines.filter((l) => l.id === e.id);
      // The one that says least: no number, then the shortest.
      const weakest = [...own].sort(
        (a, b) => Number(NUMBER.test(a.text)) - Number(NUMBER.test(b.text)) || a.text.length - b.text.length,
      )[0];
      if (!weakest) continue;
      add({
        check: 'bulletCount',
        cost,
        title: fmt(t.count.many, { n: e.n }),
        why: t.count.manyWhy,
        place,
        before: weakest.text,
        target: { at: 'bullet', list: e.list, id: e.id, i: weakest.i },
        how: { kind: 'act', label: t.count.remove, safe: false },
      });
    }
  }
  if (n === 0) {
    const place = t.wholeCv;
    const first = entries[0];
    // Shared out over the checks it belongs to, so each keeps its own points.
    for (const [check, points] of [
      ['quantified', POINTS.quantified],
      ['actionVerbs', POINTS.actionVerbs],
      ['bulletLength', POINTS.bulletLength],
    ] as const) {
      const words = t.noBullets[check];
      add({
        check,
        cost: points,
        title: words.title,
        why: words.why,
        place,
        ...(first
          ? {
              target: { at: 'addBullet', list: first.list, id: first.id },
              how: { kind: 'write', label: t.count.label, placeholder: words.placeholder, long: true },
            }
          : newWork(r)),
      });
    }
    if (entries.length === 0)
      add({
        check: 'bulletCount',
        cost: POINTS.bulletCount,
        title: t.count.none,
        why: t.count.fewWhy,
        place,
        ...newWork(r),
      });
    return;
  }

  // Openings: a verb, in the past, without "I".
  for (const l of lines) {
    const target: Target = { at: 'bullet', list: l.list, id: l.id, i: l.i };
    const first = opensWithVerb(l.text) || presentVerb(l.text);
    const weak = WEAK.test(l.text) || !first;
    const person = PRONOUNS.test(l.text);
    if (!weak && !person) continue;
    const next = reword(l.text);
    const changed = next.text !== l.text && !PRONOUNS.test(next.text) && opensWithVerb(next.text);
    const how: How =
      changed && !WEAK.test(next.text)
        ? { kind: 'swap', after: next.text, safe: next.sure }
        : { kind: 'choose', options: openings(next.text) };
    if (weak)
      add({
        check: 'actionVerbs',
        cost: POINTS.actionVerbs / n,
        title: t.verb.title,
        why: WEAK.test(l.text) ? t.verb.weak : t.verb.why,
        place: l.place,
        before: l.text,
        target,
        how,
      });
    if (person)
      add({
        check: 'pronouns',
        cost: POINTS.pronouns / n,
        title: t.person.title,
        why: t.person.why,
        place: l.place,
        before: l.text,
        target,
        how:
          how.kind === 'swap'
            ? how
            : { kind: 'write', label: t.person.label, placeholder: '', start: next.text, long: true },
      });
  }

  // Length.
  for (const l of lines) {
    const long = l.text.length > 200;
    if (!long && l.text.length >= 40) continue;
    const parts = long ? splitLine(reword(l.text).text) : null;
    const room = (entries.find((e) => e.id === l.id)?.n ?? 0) < 5;
    add({
      check: 'bulletLength',
      cost: POINTS.bulletLength / n,
      title: long ? t.size.long : t.size.short,
      why: fmt(long ? (parts && room ? t.size.split : t.size.longWhy) : t.size.shortWhy, {
        n: l.text.length,
      }),
      place: l.place,
      before: l.text,
      target: { at: 'bullet', list: l.list, id: l.id, i: l.i },
      how:
        parts && room
          ? { kind: 'swap', after: parts.join('\n'), safe: false }
          : { kind: 'write', label: t.size.label, placeholder: '', start: l.text, long: true },
    });
  }

  // Numbers: half the lines should have one.
  const have = lines.filter((l) => NUMBER.test(l.text)).length;
  const need = Math.ceil(n / 2) - have;
  if (need > 0) {
    const cost = POINTS.quantified / Math.ceil(n / 2);
    const idOf = (l: Line) =>
      `quantified|${JSON.stringify({ at: 'bullet', list: l.list, id: l.id, i: l.i })}|${l.text}`.slice(
        0,
        220,
      );
    // The fullest lines first; one the person skipped makes room for the next.
    const open = lines
      .filter((l) => !NUMBER.test(l.text))
      .sort(
        (a, b) =>
          Number(skipped.has(idOf(a))) - Number(skipped.has(idOf(b))) || b.text.length - a.text.length,
      );
    for (const l of open.slice(0, need))
      add({
        check: 'quantified',
        cost,
        title: t.number.title,
        why: fmt(t.number.why, { have, n }),
        place: l.place,
        before: l.text,
        target: { at: 'bullet', list: l.list, id: l.id, i: l.i },
        how: { kind: 'number', options: numbersFor(better(l.text)) },
      });
  }
}

/** "Lead the design of" for a job still held. */
const presentVerb = (s: string) => {
  const w = firstWord(s);
  return !/(?:ing|s)$/.test(w) && pastOf(w) !== null;
};

/** Openings to choose from when only the person knows what they did. */
function openings(text: string): string[] {
  const part =
    /^(?:i\s+|we\s+)?(?:was\s+|were\s+)?(?:helped|assisted|participated|involved|took part)\s+(?:(?:in|with|to)\s+)?(.+)$/isu.exec(
      text,
    );
  if (part?.[1]) return t.verb.shared.map((v) => `${v} ${part[1] ?? ''}`);
  const rest = text.replace(/^(?:i\s+)?worked on\s+/i, '').trim();
  const small =
    /^\p{Lu}\p{Ll}/u.test(rest) &&
    !/^(?:the|a|an)\b/i.test(rest) &&
    spell(rest.toLowerCase()).startsWith(rest.charAt(0).toLowerCase());
  const own = small ? rest.charAt(0).toLowerCase() + rest.slice(1) : rest;
  const one =
    /^(?:(?:web|mobile|desktop|android|simple|small|full)[ -])*(?:app|website|system|robot|tool|platform|game|model|program|database|page|design|report|machine|circuit)\b/i.test(
      own,
    );
  return t.verb.choices.map((v) => `${v} ${one ? 'a ' : ''}${own}`);
}

/** The line with its wording put right where that is certain, so one answer settles both. */
const better = (text: string) => {
  const next = reword(text);
  return next.sure && opensWithVerb(next.text) && !PRONOUNS.test(next.text) ? next.text : text;
};

/** Ways to put a number in a line, going by what the line is about. */
function numbersFor(text: string): { label: string; before: string; after: string }[] {
  const base = text.trim().replace(/[.;,]+$/, '');
  const picked = t.number.kinds.filter((k) => new RegExp(`\\b(?:${k.when})`, 'i').test(base));
  return [...picked, ...t.number.always]
    .filter((k, i, all) => all.findIndex((x) => x.label === k.label) === i)
    .slice(0, 4)
    .map((k) => ({ label: k.label, before: `${base}${k.before}`, after: k.after }));
}

const MONTHS = ['jan', 'feb', 'mar', 'apr', 'may', 'jun', 'jul', 'aug', 'sep', 'oct', 'nov', 'dec'];
const SHORT = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const NOW = /^(present|current|now|today|ongoing|till now|until now|to date)$/i;

interface Day {
  year: number;
  /** 0 to 11; null when only the year is written. */
  month: number | null;
  style: 'month' | 'digits' | 'year' | 'other';
  before: string;
  after: string;
}
/** Reads a date as CVs write them, with what stands around it ("Graduated 2022", "2027 (Expected)"). */
export function readDate(s: string): Day | null {
  const m =
    /^((?:expected|graduated|graduating|since|from|class of)\s+)?(.*?)(\s*\((?:expected|anticipated|planned)\))?$/i.exec(
      s.trim(),
    );
  const [, before = '', core = '', after = ''] = m ?? [];
  const named = /^([a-z]{3,9})\.?,?\s+(\d{4})$/i.exec(core);
  const month = named?.[1] ? MONTHS.indexOf(named[1].slice(0, 3).toLowerCase()) : -1;
  if (named?.[2] && month >= 0) return { year: Number(named[2]), month, style: 'month', before, after };
  const digits = /^(\d{1,2})[/.-](\d{4})$/.exec(core) ?? /^\d{1,2}[/.-](\d{1,2})[/.-](\d{4})$/.exec(core);
  if (digits?.[1] && digits[2] && Number(digits[1]) >= 1 && Number(digits[1]) <= 12)
    return { year: Number(digits[2]), month: Number(digits[1]) - 1, style: 'digits', before, after };
  if (/^\d{4}$/.test(core)) return { year: Number(core), month: null, style: 'year', before, after };
  return null;
}
const inMonths = (d: Day) => `${d.before}${SHORT[d.month ?? 0]} ${d.year}${d.after}`;
const inYears = (d: Day) => `${d.before}${d.year}${d.after}`;

function dates(r: Resume, add: Add) {
  const all = (['experience', 'projects', 'education'] as const).flatMap((list) =>
    r[list].map((e) => ({
      list,
      id: e.id,
      start: e.start.trim(),
      end: e.end.trim(),
      kind: 'kind' in e ? e.kind : '',
    })),
  );
  if (all.length === 0) {
    add({
      check: 'dates',
      cost: POINTS.dates,
      title: t.dates.missing,
      why: t.dates.missingWhy,
      place: t.wholeCv,
      target: { at: 'section', key: 'experience' },
      how: { kind: 'edit' },
    });
    return;
  }
  // A project with its kind written ("Academic Project") needs no dates.
  const due = all.filter((e) => !(e.list === 'projects' && e.kind.trim()));
  for (const e of due) {
    if (e.start || e.end) continue;
    add({
      check: 'dates',
      cost: 3 / due.length,
      title: t.dates.missing,
      why: t.dates.missingWhy,
      place: placeOf(r, e.list, e.id),
      target: { at: 'dates', list: e.list, id: e.id },
      how: { kind: 'dates' },
    });
  }

  // One way of writing dates: months for work, and for school and projects months or years throughout.
  const parts = (e: { start: string; end: string }) => [e.start, e.end].filter((d) => d && !NOW.test(d));
  const off: { e: (typeof all)[number]; how: How; why: string }[] = [];
  const work = all.filter((e) => e.list === 'experience' && parts(e).length > 0);
  for (const list of ['experience', 'projects', 'education'] as const) {
    const own = all.filter((e) => e.list === list && parts(e).length > 0);
    const read = own.map((e) => ({ e, days: parts(e).map(readDate) }));
    const days = read.flatMap((x) => x.days);
    const months = days.filter((d) => d?.month !== null && d !== null).length;
    // The CV's own way wins: digits stay digits when everything is in digits.
    const everywhere = work.flatMap((e) => parts(e).map(readDate));
    const digits = everywhere.length > 0 && everywhere.every((d) => d?.style === 'digits');
    for (const { e, days: mine } of read) {
      const bad = mine.some((d) => d === null);
      const yearsToo = days.some((d) => d?.style === 'year');
      // For work the month is what is missing; for school and projects, years alone will do.
      const mixedIn =
        yearsToo &&
        months > 0 &&
        mine.some((d) => (list === 'experience' ? d?.style === 'year' : d?.month != null));
      const other = !digits && mine.some((d) => d?.style === 'digits') && !allDigits(all);
      if (!bad && !mixedIn && !other) continue;
      if (bad || (mixedIn && list === 'experience')) {
        off.push({ e, how: { kind: 'dates' }, why: bad ? t.dates.odd : t.dates.month });
        continue;
      }
      const write = (s: string) => {
        const d = readDate(s);
        if (!d) return s;
        return mixedIn ? inYears(d) : inMonths(d);
      };
      const after = dateRange(
        NOW.test(e.start) ? e.start : write(e.start),
        NOW.test(e.end) ? e.end : write(e.end),
      );
      off.push({
        e,
        how: { kind: 'swap', after, safe: true },
        why: mixedIn ? t.dates.years : t.dates.style,
      });
    }
  }
  for (const { e, how, why } of off)
    add({
      check: 'dates',
      cost: 3 / Math.max(off.length, 1),
      title: t.dates.mixed,
      why,
      place: placeOf(r, e.list, e.id),
      before: dateRange(e.start, e.end),
      target: { at: 'dates', list: e.list, id: e.id },
      how,
    });

  // Newest first.
  const out = (['experience', 'education'] as const).filter((list) => {
    const keys = r[list].map((e) => newest(e));
    return keys.some((k, i) => i > 0 && k > (keys[i - 1] ?? Infinity));
  });
  for (const list of out)
    add({
      check: 'dates',
      cost: 2 / out.length,
      title: t.dates.order,
      why: t.dates.orderWhy,
      place: capital(headingOf(r, list).toLowerCase()),
      target: { at: 'order', list },
      how: { kind: 'act', label: t.dates.orderAct, safe: true },
    });
}
const allDigits = (all: { start: string; end: string }[]) =>
  all
    .flatMap((e) => [e.start, e.end])
    .filter((d) => d && !NOW.test(d))
    .every((d) => ['digits', 'year'].includes(readDate(d)?.style ?? ''));

/** For sorting: the end first, then the start. An entry with no dates keeps its place. */
function newest(e: { start: string; end: string }): number {
  const at = (s: string) => {
    if (NOW.test(s.trim())) return 9999 * 12;
    const d = readDate(s);
    return d ? d.year * 12 + (d.month ?? 11) : NaN;
  };
  const end = at(e.end || e.start);
  const start = at(e.start || e.end);
  return Number.isNaN(end) ? Infinity : end * 100000 + (Number.isNaN(start) ? 0 : start);
}

/** A text of the CV with its place. */
interface Text {
  text: string;
  target: Target;
  place: string;
}
interface Kept {
  line: string;
  what: string;
  target: Target;
}

/** Spelling, symbols, filler and words said too often, in every text of the CV. */
const lettersOf = (r: Resume) =>
  [r.summary, ...linesOf(r).map((l) => l.text), ...r.experience.map((e) => e.role + e.company)]
    .join('')
    .replace(/[^\p{L}]/gu, '');

/** A CV typed with the capitals lock on, which is tiring to read and hides where names begin. */
const allCapitals = (r: Resume) => {
  const letters = lettersOf(r);
  return letters.length >= 60 && letters.replace(/[^\p{Lu}]/gu, '').length >= letters.length * 0.7;
};
function capitals(r: Resume, add: Add) {
  if (!allCapitals(r)) return;
  add({
    check: 'characters',
    cost: 3,
    title: t.capitals.title,
    why: t.capitals.why,
    place: t.wholeCv,
    before: clip(linesOf(r)[0]?.text ?? r.summary, 90),
    target: { at: 'capitals' },
    how: { kind: 'act', label: t.capitals.act, safe: false },
  });
}

/** Only what is written in capitals changes, so a line already typed normally stays as it is. */
function inNormalLetters(r: Resume): Resume {
  return {
    ...r,
    headline: inTitle(r.headline),
    email: r.email.toLowerCase(),
    location: inTitle(r.location),
    summary: inSentence(r.summary),
    experience: r.experience.map((e) => ({
      ...e,
      role: inTitle(e.role),
      company: inTitle(e.company),
      team: inTitle(e.team),
      location: inTitle(e.location),
      bullets: e.bullets.map(inSentence),
    })),
    projects: r.projects.map((p) => ({
      ...p,
      name: inTitle(p.name),
      tech: spellSkills(inTitle(p.tech)),
      bullets: p.bullets.map(inSentence),
    })),
    education: r.education.map((e) => ({
      ...e,
      school: inTitle(e.school),
      degree: inTitle(e.degree),
      location: inTitle(e.location),
      details: inSentence(e.details),
    })),
    skills: r.skills.map((s) => ({ ...s, label: inTitle(s.label), items: spellSkills(inTitle(s.items)) })),
    extra: r.extra.map((x) => ({ ...x, text: x.text.split('\n').map(inTitle).join('\n') })),
  };
}

function texts(r: Resume, lines: Line[], add: Add) {
  const all: Text[] = [
    ...(r.summary.trim()
      ? [
          {
            text: r.summary,
            target: { at: 'summary' } as Target,
            place: capital(headingOf(r, 'summary').toLowerCase()),
          },
        ]
      : []),
    ...lines.map((l): Text => ({
      text: l.text,
      target: { at: 'bullet', list: l.list, id: l.id, i: l.i },
      place: l.place,
    })),
    ...r.experience.map((e): Text => ({
      text: e.role,
      target: { at: 'field', list: 'experience', id: e.id, field: 'role' },
      place: placeOf(r, 'experience', e.id),
    })),
    ...r.projects.flatMap((p) =>
      (['name', 'tech'] as const).map((field): Text => ({
        text: p[field],
        target: { at: 'field', list: 'projects', id: p.id, field },
        place: placeOf(r, 'projects', p.id),
      })),
    ),
    ...r.education.map((e): Text => ({
      text: e.degree,
      target: { at: 'field', list: 'education', id: e.id, field: 'degree' },
      place: placeOf(r, 'education', e.id),
    })),
    ...r.skills.map((s): Text => ({
      text: s.items,
      target: { at: 'skill', id: s.id },
      place: capital(headingOf(r, 'skills').toLowerCase()),
    })),
    ...r.extra.map((x): Text => ({
      text: x.text,
      target: { at: 'extra', id: x.id },
      place: capital(x.heading.toLowerCase()),
    })),
    ...sectionOrder(r)
      .filter((key) => r.headings[key] ?? r.extra.some((x) => x.id === key))
      .map((key): Text => ({
        text: headingOf(r, key),
        target: { at: 'heading', key },
        place: t.heading,
      })),
  ].filter((x) => x.text.trim());

  const share = (
    check: CheckId,
    found: { x: (typeof all)[number]; after: string; safe?: boolean }[],
    worst: number,
    words: { title: string; why: string },
  ) => {
    // Each costs the same, and enough of them cost the whole. One symbol is enough to break a reading.
    const each =
      check === 'characters'
        ? worst / Math.max(found.length, 1)
        : Math.min(worst / Math.max(found.length, 1), worst / 3);
    for (const { x, after, safe = true } of found)
      add({
        check,
        cost: each,
        title: words.title,
        why: words.why,
        place: x.place,
        before: x.text,
        target: x.target,
        how: { kind: 'swap', after, safe },
      });
  };
  /** The whole line put right at once, so nobody reads three versions of it. */
  const whole = (x: (typeof all)[number], part: string) => {
    if (x.target.at !== 'bullet') return part;
    const next = reword(x.text);
    return next.sure && opensWithVerb(next.text) && !PRONOUNS.test(next.text) && !WEAK.test(next.text)
      ? next.text
      : part;
  };
  const odd = all.filter((x) => ODD_CHARS.test(x.text) && x.target.at !== 'extra');
  share(
    'characters',
    odd.map((x) => ({ x, after: whole(x, withoutOdd(x.text)) })),
    POINTS.characters,
    t.odd,
  );
  const shouting = allCapitals(r);
  const typos = all
    // Names are written right along with the rest once the capitals are gone.
    .filter((x) => !shouting || x.text !== x.text.toUpperCase())
    .map((x) => ({ x, after: byLine(x.text, x.target.at === 'skill' ? spellSkills : spell) }))
    .filter(({ x, after }) => after !== x.text)
    .map(({ x, after }) => ({ x, after: whole(x, after) }));
  share('spelling', typos, POINTS.spelling, t.spelling);
  const wordy = all
    .filter((x) => x.target.at === 'bullet' || x.target.at === 'summary')
    .map((x) => ({ x, after: byLine(x.text, tighten) }))
    .filter(({ x, after }) => after !== x.text && after)
    .map(({ x, after }) => ({ x, after: whole(x, after) }));
  share('filler', wordy, 2, t.filler);

  const plain = r.summary.trim() ? withoutCliches(r.summary) : null;
  const summary = all.find((x) => x.target.at === 'summary');
  if (summary && plain && plain !== r.summary)
    share('filler', [{ x: summary, after: plain, safe: false }], 3, t.cliche);
  const soft = r.skills
    .map((k) => ({
      x: all.find((x) => x.target.at === 'skill' && x.target.id === k.id),
      after: withoutSoft(k.items),
    }))
    .filter((k): k is { x: (typeof all)[number]; after: string } => k.x !== undefined && k.after !== null)
    .map((k) => ({ ...k, safe: false }));
  share('filler', soft, 1.5, t.soft);
  const references = r.extra.find(
    (x) => REFERENCES.test(x.text.trim()) || /^references?$/i.test(x.heading.trim()),
  );
  if (references)
    add({
      check: 'filler',
      cost: 0.5,
      title: t.references.title,
      why: t.references.why,
      place: capital(references.heading.toLowerCase()),
      before: references.text,
      target: { at: 'extra', id: references.id },
      how: { kind: 'act', label: t.references.act, safe: true },
    });

  // The same opening again and again.
  const counts = new Map<string, Line[]>();
  for (const l of lines) counts.set(firstWord(l.text), [...(counts.get(firstWord(l.text)) ?? []), l]);
  const repeated = [...counts].filter(
    ([w, ls]) => ls.length > 2 && ls.length / lines.length > 0.25 && w in t.repeat.instead,
  );
  const extra = repeated.flatMap(([w, ls]) => ls.slice(2).map((l) => ({ w, l, n: ls.length })));
  for (const { w, l, n } of extra) {
    const others = (t.repeat.instead as Record<string, readonly string[]>)[w] ?? [];
    const free = others.filter((o) => !counts.has(o.toLowerCase()));
    const verbs = free.length ? free : others;
    add({
      check: 'filler',
      cost: 1.5 / extra.length,
      title: fmt(t.repeat.title, { word: capital(w), n }),
      why: t.repeat.why,
      place: l.place,
      before: l.text,
      target: { at: 'bullet', list: l.list, id: l.id, i: l.i },
      how: { kind: 'choose', options: verbs.map((v) => `${v} ${l.text.slice(l.text.indexOf(' ') + 1)}`) },
    });
  }
}
const byLine = (text: string, change: (s: string) => string) =>
  text
    .split('\n')
    .map((l) => l.split('\t').map(change).join('\t'))
    .join('\n');

const LOOK: Target = { at: 'look' };
const CONTACT = /@|\b(?:e-?mail|phone|mobile|address)\b[^:]{0,12}:|\+\d{2}|\b01\d{9}\b/i;

/** Drawn anew once something is changed: in one column, from the contact details alone. */
const redrawnOf = (r: Resume) => r.read != null && contentOf(r.read) !== contentOf(r);
const onCleanPage = (r: Resume) =>
  r.look === 'clean' || ([r.layout?.columns, r.layout?.untitled].includes(true) && redrawnOf(r));

function personal(r: Resume, add: Add) {
  const kept: Kept[] = [
    ...r.extra.flatMap((x) =>
      x.text.split('\n').flatMap((line) =>
        PERSONAL.filter(([re]) => re.test(line)).map(([, what]): Kept => ({
          line,
          what,
          target: { at: 'extra', id: x.id },
        })),
      ),
    ),
    ...r.skills.flatMap((s) =>
      PERSONAL.filter(([re]) => re.test(`${s.label}: ${s.items}`)).map(([, what]): Kept => ({
        line: `${s.label}: ${s.items}`,
        what,
        target: { at: 'skill', id: s.id },
      })),
    ),
    // The clean page has no such lines: it is drawn from the contact details alone.
    ...(onCleanPage(r) ? [] : (r.layout?.header ?? []))
      .filter((line) => !r.dropped.includes(line))
      .flatMap((line) =>
        PERSONAL.filter(([re]) => re.test(line)).map(([, what]): Kept => ({
          line,
          what,
          // A line that also holds the phone number or email must not go with it.
          target: CONTACT.test(line) ? LOOK : { at: 'drop', text: line },
        })),
      ),
  ];
  const seen = kept.filter((k, i) => kept.findIndex((x) => x.line === k.line) === i);
  for (const { line, what, target } of seen)
    add({
      check: 'personal',
      cost: POINTS.personal / seen.length,
      title: fmt(t.personal.title, { what }),
      why: t.personal.why,
      place: t.wholeCv,
      before: line,
      target,
      how:
        target.at === 'look'
          ? { kind: 'act', label: t.personal.clean, safe: false }
          : { kind: 'act', label: t.personal.act, safe: true },
    });
}

/** Stands for the photo in the list of what was taken out. */
const PICTURE = '#picture';

function layout(r: Resume, add: Add) {
  const p = r.layout;
  // Once something is changed, the page is drawn again: in one column, and without the picture.
  const redrawn = redrawnOf(r);
  if (!p || r.look === 'clean') return;
  const found = [
    p.columns && !redrawn && { points: 2, words: t.layout.columns, target: LOOK },
    p.untitled && !redrawn && { points: 3, words: t.layout.untitled, target: LOOK },
    p.picture &&
      !redrawn && {
        points: 1,
        words: t.layout.picture,
        target: { at: 'drop', text: PICTURE } as Target,
      },
    p.smallest < 8.6 && { points: 0.5, words: t.layout.small, target: LOOK },
    p.pages > 1 && r.experience.length < 5 && { points: 0.5, words: t.layout.pages, target: LOOK },
  ].filter((x) => typeof x === 'object');
  for (const { points, words, target } of found)
    add({
      check: 'layout',
      cost: points,
      title: words.title,
      why: words.why,
      place: t.wholeCv,
      before: '',
      target,
      how: { kind: 'act', label: target.at === 'look' ? t.layout.act : t.layout.noPicture, safe: false },
    });
}

/** Makes a finding's change. `value` is what the person chose or typed; without it, what was suggested. */
export function apply(r: Resume, f: Finding, value?: string): Resume {
  // The CV as read stays out of the copy: changes must never reach it.
  const { read, ...own } = r;
  const next: Resume = { ...structuredClone(own), read };
  const text = (value ?? (f.how.kind === 'swap' ? f.how.after : '')).trim();
  const { target } = f;
  const range = (s: string) => {
    const [start = '', end = ''] = s.split(/\s+[–—-]\s+/);
    return end ? { start: start.trim(), end: end.trim() } : { start: '', end: start.trim() };
  };
  switch (target.at) {
    case 'bullet': {
      const e = next[target.list].find((x) => x.id === target.id);
      if (!e) return r;
      const added =
        f.how.kind === 'act'
          ? []
          : text
              .split('\n')
              .map((l) => l.trim())
              .filter(Boolean);
      e.bullets.splice(target.i, 1, ...added);
      return next;
    }
    case 'addBullet': {
      const e = next[target.list].find((x) => x.id === target.id);
      if (!e || !text) return r;
      e.bullets = [
        ...filled(e.bullets),
        ...text
          .split('\n')
          .map((l) => l.replace(/^[•*–-]\s*/, '').trim())
          .filter(Boolean),
      ];
      return next;
    }
    case 'contact':
      next[target.field] = text;
      return next;
    case 'link': {
      if (!text) return r;
      const label = text.replace(/^https?:\/\/(?:www\.)?/i, '').replace(/\/+$/, '');
      next.links.splice(target.i ?? next.links.length, target.i === undefined ? 0 : 1, {
        label,
        url: /^https?:/i.test(text) ? text : `https://${text}`,
      });
      return next;
    }
    case 'dates': {
      const e = next[target.list].find((x) => x.id === target.id);
      if (!e || !text) return r;
      Object.assign(e, range(text));
      return next;
    }
    case 'order': {
      const sorted = <T extends { start: string; end: string }>(a: T[]) =>
        a
          .map((e, i) => ({ e, i, k: newest(e) }))
          .sort((x, y) => (x.k === y.k ? x.i - y.i : y.k - x.k))
          .map((x) => x.e);
      if (target.list === 'experience') next.experience = sorted(next.experience);
      else if (target.list === 'education') next.education = sorted(next.education);
      return next;
    }
    case 'field': {
      const e = next[target.list].find((x) => x.id === target.id);
      if (e && target.field in e) Object.assign(e, { [target.field]: text });
      if (e && 'role' in e && target.field === 'company') e.role = e.role.replace(VAGUE_AT, '');
      return next;
    }
    case 'summary':
      next.summary = text;
      return next;
    case 'skill': {
      if (f.how.kind === 'act') next.skills = next.skills.filter((s) => s.id !== target.id);
      else next.skills = next.skills.map((s) => (s.id === target.id ? { ...s, items: text } : s));
      return next;
    }
    case 'addSkills':
      if (!text) return r;
      next.skills = [
        ...next.skills.filter((s) => s.items.trim()),
        { id: newId('skl'), label: '', items: text },
      ];
      if (!sectionOrder(next).includes('skills')) next.order.push('skills');
      return next;
    case 'extra': {
      if (f.how.kind !== 'act') next.extra = next.extra.map((x) => (x.id === target.id ? { ...x, text } : x));
      else if (f.check === 'personal')
        next.extra = next.extra
          .map((x) =>
            x.id === target.id
              ? {
                  ...x,
                  text: x.text
                    .split('\n')
                    .filter((l) => l !== f.before)
                    .join('\n'),
                }
              : x,
          )
          .filter((x) => x.text.trim());
      else next.extra = next.extra.filter((x) => x.id !== target.id);
      return next;
    }
    case 'drop':
      next.dropped = [...next.dropped, target.text];
      return next;
    case 'heading':
      if (next.extra.some((x) => x.id === target.key))
        next.extra = next.extra.map((x) => (x.id === target.key ? { ...x, heading: text } : x));
      else next.headings[target.key] = text;
      return next;
    case 'stops':
      return sameEndings(next);
    case 'capitals':
      return inNormalLetters(next);
    case 'look':
      next.look = 'clean';
      return next;
    case 'addEntry':
      return value ? withEntry(next, JSON.parse(value) as EntryDraft) : r;
    case 'section':
      return r;
  }
}

/** What can be fixed without asking: corrections that keep what the CV says. */
export const isSafe = (f: Finding) =>
  (f.how.kind === 'swap' || f.how.kind === 'act') && f.how.safe && !f.skipped;

/** Makes every safe fix. One can bring up the next (a line without "I" may still open weakly), so it repeats. */
export function applySafe(r: Resume): { resume: Resume; fixed: number } {
  let resume = r;
  let fixed = 0;
  for (let guard = 0; guard < 300; guard++) {
    const f = review(resume).findings.find(isSafe);
    if (!f) break;
    const next = apply(resume, f);
    if (JSON.stringify(next) === JSON.stringify(resume)) break;
    resume = next;
    fixed += 1;
  }
  return { resume, fixed };
}
