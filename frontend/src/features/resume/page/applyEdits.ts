import { dateRange, filled, headingOf, sectionOrder, type Resume } from '../model';
import {
  bulletLines,
  centre,
  educationLines,
  experienceLines,
  headerLines,
  headingLines,
  plainLook,
  projectLines,
  sectionLines,
  skillLines,
  webAddress,
  type Look,
} from './compose';
import {
  bare,
  isMarked,
  locate,
  removeLines,
  replaceRange,
  setWords,
  tailAt,
  type Range,
  type Setting,
} from './editFlow';
import { endOf, lineText, type Flow, type FlowLine } from './model';

/**
 * Brings a CV's page up to date with what the person changed: the CV as it was read from the file is
 * compared with the CV now, and each difference is made where that text stands on the page. A part whose
 * words cannot be found again is set anew in the file's own look.
 */

interface EntryPlace {
  id: string;
  from: number;
  /** The last line of the entry. */
  to: number;
  /** The last line of its heading, before the bullets. */
  head: number;
  bullets: (Range | null)[];
}
interface SectionPlace {
  key: string;
  /** The heading's line. */
  at: number;
  /** The last line of the section. */
  to: number;
  entries: EntryPlace[];
}
interface Placed {
  /** The last line of the name and contact details. */
  header: number;
  sections: SectionPlace[];
}

const listed = (r: Resume, key: string): boolean =>
  key === 'summary'
    ? Boolean(r.summary.trim())
    : key === 'education'
      ? r.education.length > 0
      : key === 'experience'
        ? r.experience.length > 0
        : key === 'projects'
          ? r.projects.length > 0
          : key === 'skills'
            ? r.skills.length > 0
            : r.extra.some((x) => x.id === key && x.text.trim());

/** Finds every section, entry and bullet of a CV on its page. */
function place(flow: Flow, r: Resume): Placed {
  const { lines } = flow;
  const headings: { key: string; at: number }[] = [];
  const taken = new Set<number>();
  for (const key of sectionOrder(r)) {
    if (!listed(r, key)) continue;
    const title = bare(headingOf(r, key));
    const at = lines.findIndex((l, i) => !taken.has(i) && i > 0 && bare(lineText(l.atoms)) === title);
    if (at < 0) continue;
    taken.add(at);
    headings.push({ key, at });
  }
  headings.sort((a, b) => a.at - b.at);
  return {
    header: (headings[0]?.at ?? lines.length) - 1,
    sections: headings.map(({ key, at }, i) => {
      const to = (headings[i + 1]?.at ?? lines.length) - 1;
      return { key, at, to, entries: placeEntries(flow, r, key, at + 1, to + 1) };
    }),
  };
}

function placeEntries(flow: Flow, r: Resume, key: string, from: number, end: number): EntryPlace[] {
  const { lines } = flow;
  const items =
    key === 'experience'
      ? r.experience.map((e) => ({
          id: e.id,
          heads: [e.role, e.company, e.team],
          bullets: filled(e.bullets),
        }))
      : key === 'projects'
        ? r.projects.map((p) => ({ id: p.id, heads: [p.name, p.tech], bullets: filled(p.bullets) }))
        : key === 'education'
          ? r.education.map((e) => ({ id: e.id, heads: [e.school, e.degree, e.details], bullets: [] }))
          : key === 'skills'
            ? r.skills.map((s) => ({ id: s.id, heads: [s.items], bullets: [] }))
            : [];
  const out: EntryPlace[] = [];
  let cursor = from;
  for (const item of items) {
    const heads = item.heads
      .map((h) => (h.trim() ? locate(lines, h, cursor, end) : null))
      .filter((h) => h !== null);
    const bullets: (Range | null)[] = [];
    let last = Math.min(...heads.map((h) => h.from.line), end);
    for (const b of item.bullets) {
      const at = locate(lines, b, Math.max(cursor, last), end);
      bullets.push(at);
      if (at) last = at.to.line;
    }
    const firstBullet = bullets.find((b) => b !== null)?.from.line ?? Infinity;
    const own = heads.filter((h) => h.from.line <= firstBullet);
    if (own.length === 0) continue;
    const top = Math.min(...own.map((h) => h.from.line));
    // Lines between the title and the first bullet, such as dates of their own, belong to the title.
    const head = Math.max(...own.map((h) => h.to.line), firstBullet < Infinity ? firstBullet - 1 : 0);
    out.push({ id: item.id, from: top, to: Math.max(head, last), head, bullets });
    cursor = Math.max(head, last) + (key === 'skills' || bullets.length ? 1 : 0);
    if (key !== 'skills' && !bullets.length) cursor = head + 1;
  }
  // What stands between two entries belongs to the one above: a line that was read into neither.
  out.forEach((e, i) => {
    e.to = (out[i + 1]?.from ?? end) - 1;
    if (key !== 'skills' && !e.bullets.some(Boolean)) e.head = e.to;
  });
  return out;
}

const copyLine = (l: FlowLine): FlowLine => ({
  ...l,
  atoms: l.atoms.map((a) => ({ ...a })),
  rules: l.rules.map((r) => ({ ...r })),
});

const middle = (values: number[], otherwise: number) => {
  const sorted = values.filter((v) => v > 0).sort((a, b) => a - b);
  return sorted[Math.floor(sorted.length / 2)] ?? otherwise;
};

/** The look of the person's own page, for parts that have to be set new. */
export function lookOf(flow: Flow, r: Resume): Look {
  const at = place(flow, r);
  const { lines } = flow;
  const styles = lines.flatMap((l) => l.atoms).filter((a) => !a.style.bold && !a.style.italic && !a.url);
  const tally = new Map<string, number>();
  for (const a of styles) {
    const k = JSON.stringify(a.style);
    tally.set(k, (tally.get(k) ?? 0) + a.text.length);
  }
  const common = [...tally].sort((a, b) => b[1] - a[1])[0]?.[0];
  const base = plainLook(10);
  const body = styles.find((a) => JSON.stringify(a.style) === common)?.style ?? base.body;
  const bold = { ...body, bold: true };
  const styleAt = (line?: number, atom = 0) => lines[line ?? -1]?.atoms[atom]?.style;
  const entryIn = (key: string) => at.sections.find((s) => s.key === key)?.entries ?? [];
  const jobs = [...entryIn('experience'), ...entryIn('projects')];
  const entries = [...jobs, ...entryIn('education')];
  const head = at.sections[0] ? lines[at.sections[0].at] : undefined;
  const marked = lines.find((l, i) => isMarked(l) && jobs.some((e) => i > e.head && i <= e.to));
  const [mark, afterMark] = marked?.atoms ?? [];
  const unmarked = jobs.flatMap((e) => e.bullets).find((b) => b !== null);
  const headMark = head && isMarked(head) ? head.atoms[0] : undefined;
  const headFont = head?.atoms[headMark ? 1 : 0]?.style ?? { ...bold, size: body.size * 1.1 };
  const headText = head ? lineText(head.atoms) : '';
  const titled = lines[entries[0]?.from ?? -1];
  const tail = titled ? tailAt(titled, flow.right) : 0;
  const under = entries.find((e) => e.head > e.from);
  const line = body.size * 1.22;
  const gapsOf = (from: (string | number)[]) => from.map((i) => lines[Number(i)]?.gap ?? 0);
  const job = r.experience.find((e) => e.role.trim() && e.company.trim());
  const jobAt = entries.find((e) => e.id === job?.id);
  const same = job && jobAt ? between(flow, job.role, job.company, jobAt) : null;
  const skill = entryIn('skills')[0];
  const label = r.skills.find((s) => s.id === skill?.id)?.label;
  const labelAt = skill && label ? locate(lines, label, skill.from, skill.to + 1) : null;
  const x = head?.atoms[0]?.x ?? flow.left;
  return {
    centred: (lines[0]?.atoms[0]?.x ?? 0) > flow.left + 12,
    name: styleAt(0) ?? { ...bold, size: body.size * 1.8 },
    contact: styleAt(Math.min(1, at.header)) ?? body,
    heading: {
      style: headFont,
      rules: head?.rules ?? [],
      caps: headText !== '' && headText === headText.toUpperCase(),
      centred: Boolean(head && x > flow.left + 12),
      x: x > flow.left + 12 ? flow.left : x,
      mark: headMark
        ? { text: headMark.text, style: headMark.style, glued: head?.atoms[1]?.glued ?? false }
        : null,
      end: /\s*:$/.exec(headText)?.[0] ?? '',
    },
    title: titled?.atoms[0]?.style ?? bold,
    sub: under ? (styleAt(under.head) ?? body) : body,
    tail: titled?.atoms[tail]?.style ?? body,
    body,
    label: labelAt ? (styleAt(labelAt.from.line, labelAt.from.atom) ?? bold) : bold,
    bullet:
      mark && afterMark
        ? { mark: mark.text, style: mark.style, x: mark.x, textX: afterMark.x }
        : unmarked
          ? null
          : { mark: '•', style: body, x: flow.left + 9, textX: flow.left + 20 },
    joined: same,
    gaps: {
      heading: middle(gapsOf(at.sections.slice(1).map((s) => s.at)), line * 1.6),
      first: middle(gapsOf(at.sections.map((s) => s.at + 1)), line * 1.3),
      entry: middle(
        gapsOf(
          ['experience', 'projects'].flatMap((k) =>
            entryIn(k)
              .slice(1)
              .map((e) => e.from),
          ),
        ),
        line * 1.2,
      ),
      sub: middle(gapsOf(entries.filter((e) => e.head > e.from).map((e) => e.head)), line),
      list: middle(gapsOf(jobs.filter((e) => e.to > e.head).map((e) => e.head + 1)), line),
      bullet: middle(gapsOf(jobs.flatMap((e) => e.bullets.slice(1).map((b) => b?.from.line ?? -1))), line),
      line: middle(
        gapsOf(
          entryIn('skills')
            .slice(1)
            .map((e) => e.from),
        ),
        line,
      ),
    },
  };
}

/** What stands between two texts on one line (" · ", ", "), or null when they are on different lines. */
function between(flow: Flow, a: string, b: string, e: EntryPlace): string | null {
  const one = locate(flow.lines, a, e.from, e.head + 1);
  const two = locate(flow.lines, b, e.from, e.head + 1);
  if (!one || two?.from.line !== one.to.line || two.from.atom <= one.to.atom) return null;
  const atoms = flow.lines[one.to.line]?.atoms ?? [];
  if (two.from.atom >= tailAt({ atoms, rules: [], gap: 0 }, flow.right)) return null;
  const rest = atoms[one.to.atom]?.text.slice(one.to.char + 1) ?? '';
  const words = [rest, ...atoms.slice(one.to.atom + 1, two.from.atom).map((x) => x.text)].filter(Boolean);
  const text = words.join(' ');
  const close = rest !== '' || atoms[one.to.atom + 1]?.glued === true;
  return text ? (close ? `${text} ` : ` ${text} `) : ' ';
}

/** Puts sections and entries in their new order, and leaves out those that are gone. */
function reorder(flow: Flow, was: Resume, now: Resume): void {
  const at = place(flow, was);
  if (at.sections.length === 0) return;
  const block = (from: number, to: number) => flow.lines.slice(from, to + 1);
  const wanted = sectionOrder(now).filter((k) => listed(now, k));
  const gaps = at.sections.map((s) => flow.lines[s.at]?.gap ?? 0);
  const usual = middle(gaps.slice(1), gaps[0] ?? 0);
  const kept = [
    ...wanted.flatMap((k) => at.sections.filter((s) => s.key === k)),
    // A section the reading missed stays where it is found, at the end of what is kept.
  ];
  const ids = (key: string): string[] | null =>
    key === 'experience'
      ? now.experience.map((e) => e.id)
      : key === 'projects'
        ? now.projects.map((p) => p.id)
        : key === 'education'
          ? now.education.map((e) => e.id)
          : key === 'skills'
            ? now.skills.map((s) => s.id)
            : null;
  const out = block(0, at.header);
  kept.forEach((s, i) => {
    const [heading] = block(s.at, s.at);
    if (heading)
      out.push({
        ...heading,
        gap: i === 0 ? (gaps[0] ?? usual) : at.sections[0] === s ? usual : heading.gap,
      });
    const order = ids(s.key);
    const first = s.entries[0];
    if (!order || !first) {
      out.push(...block(s.at + 1, s.to));
      return;
    }
    out.push(...block(s.at + 1, first.from - 1));
    const firstGap = flow.lines[first.from]?.gap ?? 0;
    const others = middle(
      s.entries.slice(1).map((e) => flow.lines[e.from]?.gap ?? 0),
      firstGap,
    );
    order
      .flatMap((id) => s.entries.filter((e) => e.id === id))
      .forEach((e, j) => {
        const own = block(e.from, e.to);
        const [top] = own;
        const moved = j === 0 ? e !== first : e === first;
        if (top && moved) own[0] = { ...top, gap: j === 0 ? firstGap : others };
        out.push(...own);
      });
  });
  flow.lines = out;
}

/** The CV as read, with its parts in today's order and without the ones that were taken out. */
function reordered(was: Resume, now: Resume): Resume {
  const sorted = <T extends { id: string }>(a: T[], b: { id: string }[]) =>
    b.flatMap(({ id }) => a.filter((x) => x.id === id));
  return {
    ...was,
    order: sectionOrder(now),
    education: sorted(was.education, now.education),
    experience: sorted(was.experience, now.experience),
    projects: sorted(was.projects, now.projects),
    skills: sorted(was.skills, now.skills),
    extra: sorted(was.extra, now.extra),
  };
}

const wordSet = (s: string) => new Set(s.toLowerCase().match(/[\p{L}\p{N}+#]+/gu) ?? []);
export function likeness(a: string, b: string): number {
  const x = wordSet(a);
  const y = wordSet(b);
  if (x.size + y.size === 0) return 1;
  let both = 0;
  for (const w of x) if (y.has(w)) both += 1;
  return (2 * both) / (x.size + y.size);
}

/** Which old line became which new one: pairs of places, with -1 for a line that is gone or new. */
export function pairUp(a: string[], b: string[]): [number, number][] {
  const cost = Array.from({ length: a.length + 1 }, () => new Array<number>(b.length + 1).fill(0));
  const at = (i: number, j: number) => cost[i]?.[j] ?? Infinity;
  const change = (i: number, j: number) => (a[i] === b[j] ? 0 : 1.05 - likeness(a[i] ?? '', b[j] ?? ''));
  const DROP = 0.55;
  for (let i = a.length; i >= 0; i--)
    for (let j = b.length; j >= 0; j--) {
      const row = cost[i];
      if (!row || (i === a.length && j === b.length)) continue;
      row[j] = Math.min(
        i < a.length && j < b.length ? at(i + 1, j + 1) + change(i, j) : Infinity,
        i < a.length ? at(i + 1, j) + DROP : Infinity,
        j < b.length ? at(i, j + 1) + DROP : Infinity,
      );
    }
  const out: [number, number][] = [];
  let i = 0;
  let j = 0;
  while (i < a.length || j < b.length) {
    const here = at(i, j);
    if (i < a.length && j < b.length && Math.abs(here - at(i + 1, j + 1) - change(i, j)) < 1e-9)
      out.push([i++, j++]);
    else if (i < a.length && Math.abs(here - at(i + 1, j) - DROP) < 1e-9) out.push([i++, -1]);
    else out.push([-1, j++]);
  }
  return out;
}

export interface Edited {
  flow: Flow;
  /** Parts that were set anew because their words could not be found in place. */
  reset: string[];
}

export function applyEdits({ faces, flow: source }: Setting, was: Resume, now: Resume): Edited {
  const flow: Flow = { ...source, lines: source.lines.map(copyLine) };
  const set: Setting = { faces, flow };
  const look = lookOf(source, was);
  const reset: string[] = [];
  reorder(flow, was, now);
  const old = reordered(was, now);
  const at = place(flow, old);
  // From the bottom up, so the places of what is still to do never move.
  const jobs: { line: number; atom: number; run: () => void }[] = [];
  const add = (line: number, atom: number, run: () => void) => jobs.push({ line, atom, run });
  const insert = (after: number, lines: () => FlowLine[]) =>
    add(after, Infinity, () => flow.lines.splice(after + 1, 0, ...lines()));

  /** Changes one text between two lines; false when it is not found there. */
  const change = (a: string, b: string, from: number, to: number, fits?: (r: Range) => boolean): boolean => {
    if (a.trim() === b.trim()) return true;
    const range =
      locate(flow.lines, a, from, to + 1, fits) ?? (fits ? locate(flow.lines, a, from, to + 1) : null);
    if (!range) return false;
    const shown = textIn(flow, range);
    const next =
      shown !== shown.toLowerCase() && shown === shown.toUpperCase() && a !== a.toUpperCase()
        ? b.toUpperCase()
        : b.trim();
    add(range.from.line, range.from.atom + range.from.char / 1000, () => replaceRange(set, range, next));
    return true;
  };
  const inTail = (r: Range) => {
    const line = flow.lines[r.from.line];
    return Boolean(line && r.from.atom >= tailAt(line, flow.right));
  };
  const dates = (
    a: { start: string; end: string },
    b: { start: string; end: string },
    e: EntryPlace,
    head = e.head,
  ): boolean => {
    if (dateRange(a.start, a.end) === dateRange(b.start, b.end)) return true;
    if (!dateRange(a.start, a.end)) {
      const line = flow.lines[e.from];
      if (!line || tailAt(line, flow.right) < line.atoms.length) return false;
      add(e.from, Infinity, () => setTail(set, look, e.from, dateRange(b.start, b.end)));
      return true;
    }
    const range =
      locate(flow.lines, `${a.start} ${a.end}`, e.from, head + 1, inTail) ??
      locate(flow.lines, `${a.start} ${a.end}`, e.from, head + 1);
    if (!range) return false;
    // The dash or word the file puts between two dates stays.
    const own = /\s*(?:–|—|-|to|until)\s*/.exec(textIn(flow, range).slice(a.start.trim().length));
    const joint = a.start.trim() && own?.index === 0 ? own[0] : ' – ';
    const next = [b.start.trim(), b.end.trim()].filter(Boolean).join(joint);
    add(range.from.line, range.from.atom, () => replaceRange(set, range, next));
    return true;
  };

  const topKept = header(set, old, now, at, change, add);
  if (!topKept) {
    jobs.splice(0);
    reset.push('header');
    const top = flow.lines[0]?.gap ?? 40;
    add(0, -1, () => flow.lines.splice(0, at.header + 1, ...headerLines(set, look, now, top)));
  }

  // Lines of the top part that were taken out, such as a date of birth.
  for (const text of topKept ? now.dropped.filter((d) => !was.dropped.includes(d)) : []) {
    const line = flow.lines.findIndex((l, i) => i <= at.header && bare(lineText(l.atoms)) === bare(text));
    if (line >= 0) add(line, 0, () => removeLines(flow, line, line));
  }

  const present = new Set(at.sections.map((s) => s.key));
  for (const s of at.sections) {
    const before = jobs.length;
    const ok = section(s);
    if (ok) continue;
    // Something could not be found: the whole section is set again in the same look.
    jobs.splice(before);
    reset.push(s.key);
    const gap = flow.lines[s.at]?.gap ?? look.gaps.heading;
    add(s.at, -1, () => {
      const fresh = sectionLines(set, look, now, s.key);
      const [first] = fresh;
      if (first) first.gap = gap;
      flow.lines.splice(s.at, s.to - s.at + 1, ...fresh);
    });
  }
  // Sections that are new, or that were never found on the page.
  const wanted = sectionOrder(now).filter((k) => listed(now, k));
  wanted.forEach((key, i) => {
    if (present.has(key)) return;
    if (listed(old, key)) reset.push(key);
    const above = wanted
      .slice(0, i)
      .reverse()
      .find((k) => present.has(k));
    const after = above ? (at.sections.find((s) => s.key === above)?.to ?? at.header) : at.header;
    insert(after, () => sectionLines(set, look, now, key));
  });

  function section(s: SectionPlace): boolean {
    const title = [headingOf(old, s.key), headingOf(now, s.key)] as const;
    if (title[0] !== title[1] && !change(title[0], title[1], s.at, s.at))
      add(s.at, 0, () => {
        const [line] = headingLines(set, look, title[1], flow.lines[s.at]?.gap);
        const old = flow.lines[s.at];
        if (line && old) flow.lines[s.at] = { ...line, rules: old.rules };
      });
    const from = s.at + 1;
    if (s.key === 'summary') return change(old.summary, now.summary, from, s.to);
    if (s.key === 'experience') {
      return entries(
        s,
        old.experience,
        now.experience,
        (e, gap) => experienceLines(set, look, e, gap),
        (a, b, e) =>
          [
            // A company that was not named goes beside the role, on the same line.
            ...(a.company || !b.company
              ? [change(a.role, b.role, e.from, e.head), change(a.company, b.company, e.from, e.head)]
              : [change(a.role, `${b.role}${look.joined ?? ', '}${b.company}`, e.from, e.head)]),
            change(a.team, b.team, e.from, e.head),
            a.location === b.location ||
              (a.location ? change(a.location, b.location, e.from, e.head) : false),
            dates(a, b, e),
            bullets(e, filled(a.bullets), filled(b.bullets)),
          ].every(Boolean),
      );
    }
    if (s.key === 'projects') {
      return entries(
        s,
        old.projects,
        now.projects,
        (p, gap) => projectLines(set, look, p, gap),
        (a, b, e) =>
          [
            change(a.name, b.name, e.from, e.head),
            a.tech === b.tech || (a.tech ? change(a.tech, b.tech, e.from, e.head) : false),
            a.kind === b.kind || (a.kind ? change(a.kind, b.kind, e.from, e.head, inTail) : false),
            dates(a, b, e),
            a.link === b.link || link(b.name, b.link, e),
            bullets(e, filled(a.bullets), filled(b.bullets)),
          ].every(Boolean),
      );
    }
    if (s.key === 'education') {
      return entries(
        s,
        old.education,
        now.education,
        (e, gap) => educationLines(set, look, e, gap),
        (a, b, e) =>
          [
            change(a.school, b.school, e.from, e.to),
            a.degree === b.degree || (a.degree ? change(a.degree, b.degree, e.from, e.to) : false),
            a.location === b.location || (a.location ? change(a.location, b.location, e.from, e.to) : false),
            a.details === b.details || (a.details ? change(a.details, b.details, e.from, e.to) : false),
            dates(a, b, e, e.to),
          ].every(Boolean),
      );
    }
    if (s.key === 'skills') {
      return entries(
        s,
        old.skills,
        now.skills,
        (x, gap) => skillLines(set, look, x, gap),
        (a, b, e) => {
          // A label JobRadar gave ("Skills") is not on the page.
          const shown = locate(flow.lines, a.label, e.from, e.to + 1);
          const label = a.label === b.label || (shown ? change(a.label, b.label, e.from, e.to) : false);
          return label && (skillList(a.items, b.items, e) || change(a.items, b.items, e.from, e.to));
        },
      );
    }
    const a = (old.extra.find((x) => x.id === s.key)?.text ?? '').split('\n');
    const b = (now.extra.find((x) => x.id === s.key)?.text ?? '').split('\n');
    if (a.join('\n') === b.join('\n')) return true;
    if (a.length !== b.length) return false;
    return a.every((line, i) => {
      const next = b[i] ?? '';
      if (line === next) return true;
      const one = line.split('\t');
      const two = next.split('\t');
      return one.length === two.length && one.every((part, j) => change(part, two[j] ?? '', from, s.to));
    });
  }

  function entries<T extends { id: string }>(
    s: SectionPlace,
    a: T[],
    b: T[],
    fresh: (item: T, gap: number) => FlowLine[],
    same: (a: T, b: T, e: EntryPlace) => boolean,
  ): boolean {
    // Every entry the file has must be found, or a change could land in the wrong one.
    if (a.length !== s.entries.length) return JSON.stringify(a) === JSON.stringify(b);
    let after = s.at;
    const added: { after: number; item: T; first: boolean }[] = [];
    const found: boolean[] = [];
    b.forEach((item, i) => {
      const place = s.entries.find((e) => e.id === item.id);
      const before = a.find((x) => x.id === item.id);
      if (place && before) {
        after = place.to;
        found.push(same(before, item, place));
      } else added.push({ after, item, first: i === 0 });
    });
    if (found.includes(false)) return false;
    const usual = s.key === 'skills' ? look.gaps.line : look.gaps.entry;
    for (const x of added.reverse()) insert(x.after, () => fresh(x.item, x.first ? look.gaps.first : usual));
    return true;
  }

  /** Skills set one to a line stay one to a line. False when they are written in a row. */
  function skillList(a: string, b: string, e: EntryPlace): boolean {
    if (a === b) return true;
    const split = (s: string) => s.split(/\s*[,;]\s*(?![^()]*\))/).filter(Boolean);
    const [old, next] = [split(a), split(b)];
    let from = e.from;
    const places = old.map((item) => {
      const range = locate(flow.lines, item, from, e.to + 1);
      if (range) from = range.to.line + 1;
      return range;
    });
    if (old.length < 2 || places.some((x) => !x || x.from.line !== x.to.line)) return false;
    let after = e.from - 1;
    const added: { after: number; text: string }[] = [];
    for (const [i, j] of pairUp(old, next)) {
      const range = i >= 0 ? places[i] : null;
      const text = j >= 0 ? (next[j] ?? '') : '';
      if (!range) {
        added.push({ after, text });
        continue;
      }
      after = range.to.line;
      if (!text) add(range.from.line, 0, () => removeLines(flow, range.from.line, range.to.line));
      else if (text !== old[i]) add(range.from.line, range.from.atom, () => replaceRange(set, range, text));
    }
    for (const x of added.reverse())
      insert(x.after, () => {
        const like = flow.lines[Math.max(x.after, e.from)];
        const style = like?.atoms[isMarked(like) ? 1 : 0];
        const mark = like && isMarked(like) ? like.atoms[0] : undefined;
        if (!like || !style) return [];
        const own = {
          ...look,
          body: style.style,
          bullet: mark ? { mark: mark.text, style: mark.style, x: mark.x, textX: style.x } : null,
        };
        return bulletLines(set, own, x.text, flow.lines[e.from + 1]?.gap ?? look.gaps.line);
      });
    return true;
  }

  function bullets(e: EntryPlace, a: string[], b: string[]): boolean {
    if (a.join('\n') === b.join('\n')) return true;
    let after = e.head;
    const added: { after: number; text: string; first: boolean }[] = [];
    for (const [i, j] of pairUp(a, b)) {
      const range = i >= 0 ? e.bullets[i] : null;
      const text = j >= 0 ? (b[j] ?? '') : '';
      if (i >= 0 && !range) return false;
      if (range) {
        after = range.to.line;
        if (a[i] === text) continue;
        if (!text) add(range.from.line, 0, () => removeLines(flow, range.from.line, range.to.line));
        else add(range.from.line, range.from.atom, () => replaceRange(set, range, text));
      } else added.push({ after, text, first: after === e.head });
    }
    for (const x of added.reverse())
      insert(x.after, () => bulletLines(set, look, x.text, x.first ? look.gaps.list : look.gaps.bullet));
    return true;
  }

  function link(name: string, url: string, e: EntryPlace): boolean {
    add(e.from, -1, () => {
      const range = locate(flow.lines, name, e.from, e.head + 1);
      if (range) setUrl(flow, range, webAddress(url));
    });
    return true;
  }

  // Later lines first; at one place, what is added after a line before what changes in it.
  jobs
    .map((j, i) => ({ ...j, i }))
    .sort((x, y) => y.line - x.line || y.atom - x.atom || x.i - y.i)
    .forEach((j) => j.run());
  return { flow, reset };
}

/**
 * Name and contact details; false when one could not be placed. What is new (a phone number, a LinkedIn
 * address) goes after the last detail there, the way the file sets them: in the row, or on a line of its own.
 */
function header(
  set: Setting,
  old: Resume,
  now: Resume,
  at: Placed,
  change: (a: string, b: string, from: number, to: number) => boolean,
  add: (line: number, atom: number, run: () => void) => void,
): boolean {
  const { flow } = set;
  if (old.name.trim() !== now.name.trim() && !(old.name.trim() && change(old.name, now.name, 0, at.header)))
    return false;
  if (old.links.length > now.links.length) return false;
  if (old.headline.trim() !== now.headline.trim() && !headline(set, old, now, at, change, add)) return false;
  const mail = (s: string) => (s.trim() ? `mailto:${s.trim()}` : undefined);
  const items: { a: string; b: string; label: string; url?: string | undefined; moved?: boolean }[] = [
    { a: old.location, b: now.location, label: 'Address' },
    { a: old.phone, b: now.phone, label: 'Phone' },
    { a: old.email, b: now.email, label: 'Email', url: mail(now.email) },
    ...now.links.map((l, i) => ({
      a: old.links[i]?.label ?? '',
      b: l.label || l.url,
      label: /linkedin/i.test(l.url) ? 'LinkedIn' : /github/i.test(l.url) ? 'GitHub' : 'Link',
      url: webAddress(l.url),
      moved: old.links[i] !== undefined && old.links[i].url !== l.url,
    })),
  ];
  const fresh = items.filter((x) => !x.a.trim() && x.b.trim());
  const changed = items.filter((x) => x.a.trim() && (x.a.trim() !== x.b.trim() || x.moved));
  if (fresh.length === 0 && changed.length === 0) return true;
  if (items.some((x) => x.a.trim() && !x.b.trim())) return false;
  const placed = items.flatMap((x) => {
    const range = x.a.trim() ? locate(flow.lines, x.a, 0, at.header + 1) : null;
    return range ? [{ x, range }] : [];
  });
  const last = placed.sort(
    (p, q) => q.range.to.line - p.range.to.line || q.range.to.atom - p.range.to.atom,
  )[0];
  if (!last || changed.some((x) => !placed.some((p) => p.x === x))) return false;

  const line = last.range.to.line;
  const own = flow.lines[line];
  const row = lineText(own?.atoms ?? []);
  const mark = /\s([|•·◆⋄]|[-–—])\s/.exec(row)?.[1];
  const labelled = /^[\p{L} -]{3,20}?\s*:/u.test(row);
  const alone =
    labelled || (!mark && placed.filter((p) => p.range.from.line === line).length === 1 && at.header > 1);
  const more = alone ? '' : fresh.map((x) => ` ${mark ?? '|'} ${x.b.trim()}`).join('');
  for (const p of placed) {
    const next = p.x.b.trim() + (p === last ? more : '');
    if (next !== p.x.a.trim() && !change(p.x.a, next, 0, at.header)) return false;
  }
  const like = own?.atoms[own.atoms.length - 1];
  if (alone && own && like) {
    const step = flow.lines[line]?.gap ?? like.style.size * 1.2;
    const x0 = own.atoms[0]?.x ?? flow.left;
    const lines = fresh.flatMap((x) =>
      setWords(
        `${labelled ? `${x.label} : ` : ''}${x.b.trim()}`
          .split(/\s+/)
          .map((text) => ({ text, style: like.style, glued: false })),
        set,
        { x: x0, hang: x0, right: flow.right },
        { gap: Math.min(step, like.style.size * 1.8), rules: [] },
      ),
    );
    add(line, Infinity, () => flow.lines.splice(line + 1, 0, ...lines));
  }
  for (const x of [...fresh, ...changed])
    if (x.url)
      add(0, -2, () => {
        const range = locate(flow.lines, x.b, 0, at.header + 1 + fresh.length);
        if (range) setUrl(flow, range, x.url);
      });
  return true;
}

/** The line under the name: reworded where it stands, or put there in the style of the contact details. */
function headline(
  set: Setting,
  old: Resume,
  now: Resume,
  at: Placed,
  change: (a: string, b: string, from: number, to: number) => boolean,
  add: (line: number, atom: number, run: () => void) => void,
): boolean {
  const { flow } = set;
  const next = now.headline.trim();
  if (!next) return false;
  if (old.headline.trim()) return change(old.headline, next, 0, at.header);
  // A CV saved before this line was read can have it on its page already.
  if (locate(flow.lines, next, 0, at.header + 1)) return true;
  const name = locate(flow.lines, old.name, 0, at.header + 1);
  const own = name && flow.lines[name.to.line];
  const like = name && flow.lines[name.to.line + 1]?.atoms[0]?.style;
  const x0 = own?.atoms[0]?.x ?? flow.left;
  if (!own || !like) return false;
  const centred =
    x0 > flow.left + 20 && Math.abs((x0 + endOf(own.atoms)) / 2 - (flow.left + flow.right) / 2) < 8;
  const lines = setWords(
    next.split(/\s+/).map((text) => ({ text, style: like, glued: false })),
    set,
    { x: centred ? flow.left : x0, hang: centred ? flow.left : x0, right: flow.right },
    { gap: like.size * 1.4, rules: [] },
  );
  if (centred) for (const l of lines) centre(l, flow);
  add(name.to.line, Infinity, () => flow.lines.splice(name.to.line + 1, 0, ...lines));
  return true;
}

function textIn(flow: Flow, { from, to }: Range): string {
  const parts: string[] = [];
  for (let l = from.line; l <= to.line; l++) {
    const atoms = flow.lines[l]?.atoms ?? [];
    const cut = atoms
      .map((a, i) => ({
        ...a,
        text: a.text.slice(
          l === from.line && i === from.atom ? from.char : 0,
          l === to.line && i === to.atom ? to.char + 1 : undefined,
        ),
        i,
      }))
      .filter((a) => (l > from.line || a.i >= from.atom) && (l < to.line || a.i <= to.atom));
    parts.push(lineText(cut));
  }
  return parts.join(' ');
}

function setUrl(flow: Flow, { from, to }: Range, url: string | undefined) {
  for (let l = from.line; l <= to.line; l++)
    flow.lines[l]?.atoms.forEach((a, i) => {
      if ((l === from.line && i < from.atom) || (l === to.line && i > to.atom)) return;
      if (url) a.url = url;
      else delete a.url;
    });
}

/** Puts dates at the right end of a line that had none. */
function setTail(set: Setting, look: Look, at: number, text: string) {
  const line = set.flow.lines[at];
  if (!line) return;
  const [tail] = sectionTail(set, look, text);
  if (!tail) return;
  const shift = set.flow.right - endOf(tail.atoms);
  line.atoms.push(...tail.atoms.map((a) => ({ ...a, x: a.x + shift })));
}
const sectionTail = (set: Setting, look: Look, text: string) =>
  skillLines(
    { ...set, flow: { ...set.flow, right: Infinity } },
    { ...look, body: look.tail },
    { id: '', label: '', items: text },
    0,
  );
