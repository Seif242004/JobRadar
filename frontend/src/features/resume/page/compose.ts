import {
  companyWithTeam,
  dateRange,
  filled,
  headingOf,
  sectionOrder,
  type Design,
  type Education,
  type Experience,
  type Project,
  type Resume,
  type SkillGroup,
} from '../model';
import { setWords, type Setting, type Word } from './editFlow';
import { endOf, type Atom, type Flow, type FlowLine, type Rule, type TextStyle } from './model';

/**
 * Sets parts of a CV from scratch in a given look: one read from the person's own file, so a new job or
 * section matches the rest of the page, or JobRadar's plain one-column look for a CV made here.
 */

export interface Look {
  centred: boolean;
  name: TextStyle;
  contact: TextStyle;
  heading: {
    style: TextStyle;
    rules: Rule[];
    caps: boolean;
    centred: boolean;
    x: number;
    /** A star or tick the file puts before each heading. */
    mark: { text: string; style: TextStyle; glued: boolean } | null;
    /** What ends each heading: " :" or nothing. */
    end: string;
  };
  title: TextStyle;
  sub: TextStyle;
  tail: TextStyle;
  body: TextStyle;
  label: TextStyle;
  /** Null when the file's lists have no mark. */
  bullet: { mark: string; style: TextStyle; x: number; textX: number } | null;
  /** What stands between the role and the company when they share a line; null when they do not. */
  joined: string | null;
  /** From the baseline above to that of the line named. */
  gaps: {
    heading: number;
    first: number;
    entry: number;
    sub: number;
    list: number;
    bullet: number;
    line: number;
  };
}

const wordsIn = (text: string, style: TextStyle, url?: string): Word[] =>
  text
    .split(/\s+/)
    .filter(Boolean)
    .map((t) => ({ text: t, style, glued: false, url }));

export const webAddress = (url: string) => {
  const u = url.trim();
  if (!u) return undefined;
  return /^(https?:|mailto:)/i.test(u) ? u : `https://${u}`;
};

/** One line of text with, at its right end, its dates or place. */
function row(
  set: Setting,
  left: Word[],
  tail: Word[],
  gap: number,
  place: { x?: number; hang?: number } = {},
): FlowLine[] {
  const x = place.x ?? set.flow.left;
  const hang = place.hang ?? x;
  const [end] = tail.length
    ? setWords(tail, set, { x: 0, hang: 0, right: Infinity }, { gap: 0, rules: [] })
    : [];
  const width = end ? endOf(end.atoms) : 0;
  const right = set.flow.right;
  const size = left[0]?.style.size ?? 10;
  const lines = setWords(
    left,
    set,
    { x, hang, right, firstRight: width ? right - width - size : right },
    { gap, rules: [] },
  );
  const first = lines[0] ?? { gap, rules: [], atoms: [] };
  if (end) first.atoms.push(...end.atoms.map((a) => ({ ...a, x: a.x + right - width })));
  return lines.length ? lines : first.atoms.length ? [first] : [];
}

export function bulletLines(set: Setting, look: Look, text: string, gap: number): FlowLine[] {
  const b = look.bullet;
  const x = b?.textX ?? set.flow.left;
  const lines = setWords(
    wordsIn(text, look.body),
    set,
    { x, hang: x, right: set.flow.right },
    { gap, rules: [] },
  );
  const [first] = lines;
  if (first && b) {
    const mark: Atom = {
      text: b.mark,
      x: b.x,
      width: look.body.size * 0.35,
      dy: 0,
      style: b.style,
      glued: false,
    };
    first.atoms.unshift(mark);
  }
  return lines;
}

const listOf = (set: Setting, look: Look, bullets: string[]) =>
  filled(bullets).flatMap((b, i) => bulletLines(set, look, b, i === 0 ? look.gaps.list : look.gaps.bullet));

function headed(
  set: Setting,
  look: Look,
  {
    title,
    under,
    dates,
    place,
    gap,
  }: { title: string; under: string; dates: string; place: string; gap: number },
): FlowLine[] {
  const oneLine = look.joined !== null && under;
  // With the dates at the right of that line, the place follows the company.
  const by = oneLine && dates && place ? `${under}, ${place}` : under;
  const top = oneLine ? [title, by].filter(Boolean).join(look.joined ?? ' · ') : title || under;
  const lines = row(set, wordsIn(top, look.title), wordsIn(dates || (oneLine ? place : ''), look.tail), gap);
  const second = oneLine || !title ? '' : under;
  const beside = dates && !oneLine ? place : '';
  if (second || beside)
    lines.push(...row(set, wordsIn(second, look.sub), wordsIn(beside, look.sub), look.gaps.sub));
  return lines;
}

export const experienceLines = (set: Setting, look: Look, e: Experience, gap: number) => [
  ...headed(set, look, {
    title: e.role,
    under: companyWithTeam(e.company, e.team),
    dates: dateRange(e.start, e.end),
    place: e.location,
    gap,
  }),
  ...listOf(set, look, e.bullets),
];

export function projectLines(set: Setting, look: Look, p: Project, gap: number): FlowLine[] {
  const tail = [p.kind.trim(), dateRange(p.start, p.end)].filter(Boolean).join(', ');
  const words = wordsIn(p.name, look.title, webAddress(p.link));
  if (p.tech.trim()) words.push(...wordsIn(`${p.name ? '| ' : ''}${p.tech}`, look.sub));
  return [...row(set, words, wordsIn(tail, look.tail), gap), ...listOf(set, look, p.bullets)];
}

export function educationLines(set: Setting, look: Look, e: Education, gap: number): FlowLine[] {
  const lines = headed(set, look, {
    title: e.degree || e.school,
    under: e.degree ? e.school : '',
    dates: dateRange(e.start, e.end),
    place: e.location,
    gap,
  });
  if (e.details.trim()) lines.push(...row(set, wordsIn(e.details, look.body), [], look.gaps.sub));
  return lines;
}

export function skillLines(set: Setting, look: Look, s: SkillGroup, gap: number): FlowLine[] {
  const label = s.label.trim() ? wordsIn(`${s.label.trim()}:`, look.label) : [];
  return row(set, [...label, ...wordsIn(s.items, look.body)], [], gap, { hang: set.flow.left + 10 });
}

export function textLines(set: Setting, look: Look, text: string, gap: number): FlowLine[] {
  return text
    .split('\n')
    .filter((l) => l.trim())
    .flatMap((l, i) => {
      const above = i === 0 ? gap : look.gaps.line;
      const bullet = /^[•–-]\s+/.exec(l);
      if (bullet) return bulletLines(set, look, l.slice(bullet[0].length), i === 0 ? gap : look.gaps.bullet);
      const parts = l.split('\t').filter((p) => p.trim());
      if (parts.length < 2) return row(set, wordsIn(l, look.body), [], above);
      return row(set, wordsIn(parts.join(' · '), look.body), [], above);
    });
}

export function headingLines(set: Setting, look: Look, text: string, gap = look.gaps.heading): FlowLine[] {
  const h = look.heading;
  const shown = h.caps ? text.toUpperCase() : text;
  const words = wordsIn(shown + h.end, h.style);
  const first = words[0];
  if (first && h.mark) {
    first.glued = h.mark.glued;
    words.unshift({ text: h.mark.text, style: h.mark.style, glued: false, url: undefined });
  }
  const [line] = setWords(words, set, { x: h.x, hang: h.x, right: Infinity }, { gap, rules: [] });
  if (!line) return [];
  if (h.centred) centre(line, set.flow);
  line.rules = h.rules.map((r) => ({ ...r }));
  return [line];
}

export function centre(line: FlowLine, flow: Flow) {
  const [first] = line.atoms;
  if (!first) return;
  const shift = (flow.left + flow.right) / 2 - (first.x + endOf(line.atoms)) / 2;
  line.atoms = line.atoms.map((a) => ({ ...a, x: a.x + shift }));
}

/** A section with its heading; nothing when the CV has nothing in it. */
export function sectionLines(set: Setting, look: Look, r: Resume, key: string): FlowLine[] {
  const { first, entry, line } = look.gaps;
  const at = (i: number) => (i === 0 ? first : entry);
  const body =
    key === 'summary'
      ? textLines(set, look, r.summary, first)
      : key === 'education'
        ? r.education.flatMap((e, i) => educationLines(set, look, e, at(i)))
        : key === 'experience'
          ? r.experience.flatMap((e, i) => experienceLines(set, look, e, at(i)))
          : key === 'projects'
            ? r.projects.flatMap((p, i) => projectLines(set, look, p, at(i)))
            : key === 'skills'
              ? r.skills.flatMap((s, i) => skillLines(set, look, s, i === 0 ? first : line))
              : textLines(set, look, r.extra.find((x) => x.id === key)?.text ?? '', first);
  return body.length ? [...headingLines(set, look, headingOf(r, key)), ...body] : [];
}

/** The name, then the contact details on as few lines as they need. */
export function headerLines(set: Setting, look: Look, r: Resume, top: number): FlowLine[] {
  const { flow } = set;
  const at = { x: flow.left, hang: flow.left, right: flow.right };
  const lines = r.name.trim() ? setWords(wordsIn(r.name, look.name), set, at, { gap: top, rules: [] }) : [];
  if (r.headline.trim())
    lines.push(
      ...setWords(wordsIn(r.headline, { ...look.contact, size: look.contact.size * 1.12 }), set, at, {
        gap: lines.length ? look.contact.size * 1.6 : top,
        rules: [],
      }),
    );
  const parts: Word[][] = [
    wordsIn(r.location, look.contact),
    wordsIn(r.phone, look.contact),
    wordsIn(r.email, look.contact, r.email.trim() ? `mailto:${r.email.trim()}` : undefined),
    ...r.links.map((l) => wordsIn(l.label.trim() || l.url, look.contact, webAddress(l.url || l.label))),
  ].filter((p) => p.length > 0);
  const words = parts.flatMap((p, i) => (i === 0 ? p : [...wordsIn('|', look.contact), ...p]));
  lines.push(...setWords(words, set, at, { gap: lines.length ? look.contact.size * 1.5 : top, rules: [] }));
  if (look.centred) for (const l of lines) centre(l, flow);
  return lines;
}

const INK = '#000000';
/** Dark enough to print as black on a grey printer. */
const NAVY = '#1f3a5f';

/** What sets the three clean pages apart; everything else about them is the same, and as easy to parse. */
const DESIGN: Record<
  Design,
  { font: string; serif: boolean; scale: number; centred: boolean; color: string; caps: boolean }
> = {
  standard: { font: 'Carlito', serif: false, scale: 1, centred: true, color: INK, caps: true },
  classic: { font: 'Times New Roman', serif: true, scale: 1.04, centred: true, color: INK, caps: true },
  modern: { font: 'Lato', serif: false, scale: 0.95, centred: false, color: NAVY, caps: false },
};

/** JobRadar's own page: one column, standard headings, nothing a reader or a parser trips over. */
export function plainLook(
  base = 10.5,
  design: Design | null | undefined = 'standard',
  air = 1,
  margin = MARGIN,
): Look {
  const d = DESIGN[design ?? 'standard'];
  const size = base * d.scale;
  const plain = (s: number, more: Partial<TextStyle> = {}): TextStyle => ({
    font: d.font,
    bold: false,
    italic: false,
    serif: d.serif,
    size: s,
    color: INK,
    ...more,
  });
  const body = plain(size);
  return {
    centred: d.centred,
    name: plain(size * (d.centred ? 1.8 : 2.1), { bold: true, color: d.color }),
    contact: plain(size * 0.95),
    heading: {
      style: plain(size * (d.caps ? 1.1 : 1.2), { bold: true, color: d.color }),
      rules: [
        { x: margin, width: LETTER_WIDTH - 2 * margin, dy: size * 0.32, thickness: 0.6, color: d.color },
      ],
      caps: d.caps,
      centred: false,
      x: margin,
      mark: null,
      end: '',
    },
    title: plain(size, { bold: true }),
    sub: plain(size, { italic: true }),
    tail: plain(size),
    body,
    label: plain(size, { bold: true }),
    bullet: { mark: '•', style: body, x: margin + 9, textX: margin + 20 },
    joined: null,
    gaps: {
      heading: size * (d.caps ? 1.75 : 1.95) * air ** 2,
      first: size * 1.5 * air ** 0.5,
      entry: size * 1.5 * air ** 1.5,
      sub: size * 1.2 * air ** 0.5,
      list: size * 1.22 * air,
      bullet: size * 1.22 * air,
      line: size * 1.22 * air,
    },
  };
}
const MARGIN = 42;
const LETTER_WIDTH = 595.28;
const LETTER_HEIGHT = 841.89;

/** Every style a look sets text in, so its fonts can be fetched before anything is measured. */
export const stylesOf = (look: Look): TextStyle[] => [
  look.name,
  look.contact,
  look.heading.style,
  look.title,
  look.sub,
  look.tail,
  look.body,
  look.label,
  ...(look.bullet ? [look.bullet.style] : []),
];

/** Type size, room between lines and side margin, tried from the roomiest: a short CV fills more of its page. */
const FITS = [
  [11.5, 1.3, MARGIN],
  [11, 1.2, MARGIN],
  [10.5, 1.1, MARGIN],
  [10.5, 1, MARGIN],
  [10, 1, MARGIN],
  [9.5, 1, MARGIN],
] as const;
/** For a page that is just too full: as tight as people set a full one-page CV themselves, never below 9 pt. */
const TIGHT = [
  [9.5, 0.95, 36],
  [9.2, 0.95, 34],
  [9, 0.93, 32],
] as const;

const heightOf = (flow: Flow) => flow.lines.reduce((s, l) => s + l.gap, 0);

/** A whole CV on a clean page, on one page when any of the settings allows it. */
export function plainFlow(faces: Setting['faces'], r: Resume): Flow {
  let readable: Flow | null = null;
  for (const [size, air, margin] of [...FITS, ...TIGHT]) {
    const look = plainLook(size, r.design, air, margin);
    const flow: Flow = {
      pageWidth: LETTER_WIDTH,
      pageHeight: LETTER_HEIGHT,
      left: margin,
      right: LETTER_WIDTH - margin,
      bottom: LETTER_HEIGHT - margin * 0.8,
      pages: 1,
      leading: 1.2 * air,
      lines: [],
    };
    const set = { faces, flow };
    flow.lines = [
      ...headerLines(set, look, r, 34 + look.name.size * 0.75),
      ...sectionOrder(r).flatMap((key) => sectionLines(set, look, r, key)),
    ];
    if (heightOf(flow) <= flow.bottom) return flow;
    // What needs a second page anyway is set in a size that reads well.
    if (size >= 9.5 && margin === MARGIN) readable = flow;
  }
  return (
    readable ?? {
      pageWidth: LETTER_WIDTH,
      pageHeight: LETTER_HEIGHT,
      left: MARGIN,
      right: MARGIN,
      bottom: 0,
      pages: 1,
      lines: [],
    }
  );
}
