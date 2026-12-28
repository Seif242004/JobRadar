import { widthOf, type Faces } from './fonts';
import { endOf, type Atom, type Flow, type FlowLine, type TextStyle } from './model';

/**
 * Changes text inside a CV's own layout: finds the words to change on the page, sets the new ones in the
 * same font at the same indent, wraps them as the file wraps, and moves what follows up or down.
 */

/** A letter's place: which line, which word of it, which letter. */
interface Spot {
  line: number;
  atom: number;
  char: number;
}
export interface Range {
  from: Spot;
  /** The last letter, itself included. */
  to: Spot;
}

const LETTER = /[\p{L}\p{N}]/u;

/** The letters and digits of a stretch of lines, each with its place, for finding text whatever its spacing. */
function letters(lines: FlowLine[], from: number, to: number) {
  const chars: string[] = [];
  const spots: Spot[] = [];
  for (let l = from; l < Math.min(to, lines.length); l++)
    lines[l]?.atoms.forEach((a, i) => {
      for (let c = 0; c < a.text.length; c++) {
        const ch = a.text[c] ?? '';
        if (!LETTER.test(ch)) continue;
        for (const low of ch.toLowerCase()) {
          chars.push(low);
          spots.push({ line: l, atom: i, char: c });
        }
      }
    });
  return { text: chars.join(''), spots };
}

/** Letters and digits alone, lower case: how text is compared here. */
export const bare = (s: string) =>
  Array.from(s.normalize('NFKC').toLowerCase())
    .filter((c) => LETTER.test(c))
    .join('');

/** Where `text` stands between two lines; null when it is not there word for word. */
export function locate(
  lines: FlowLine[],
  text: string,
  from = 0,
  to = lines.length,
  fits: (range: Range) => boolean = () => true,
): Range | null {
  const wanted = bare(text);
  if (!wanted) return null;
  const { text: hay, spots } = letters(lines, from, to);
  let best: Range | null = null;
  for (let i = hay.indexOf(wanted); i >= 0; i = hay.indexOf(wanted, i + 1)) {
    const a = spots[i];
    const b = spots[i + wanted.length - 1];
    if (!a || !b) return best;
    const range = { from: a, to: b };
    if (!fits(range)) continue;
    // "Java" must not be found inside "JavaScript".
    if (wordStart(lines, a) && wordEnd(lines, b)) return widen(lines, range, text);
    best ??= widen(lines, range, text);
  }
  return best;
}

const letterAt = (lines: FlowLine[], s: Spot, by: number) => {
  const atom = lines[s.line]?.atoms[s.atom];
  return atom?.text[s.char + by] ?? '';
};
const wordStart = (lines: FlowLine[], s: Spot) => !LETTER.test(letterAt(lines, s, -1));
const wordEnd = (lines: FlowLine[], s: Spot) => !LETTER.test(letterAt(lines, s, 1));

/** Takes in the signs the text begins and ends with: the "+" of "C++", a closing bracket, a full stop. */
function widen(lines: FlowLine[], range: Range, text: string): Range {
  const t = text.trim();
  const { from, to } = { from: { ...range.from }, to: { ...range.to } };
  const tail = /[^\p{L}\p{N}]*$/u.exec(t)?.[0] ?? '';
  for (const c of tail) {
    if (c === ' ') continue;
    const next = lines[to.line]?.atoms[to.atom + 1];
    if (letterAt(lines, to, 1) === c) to.char += 1;
    // "team player ." has its full stop standing on its own.
    else if (!letterAt(lines, to, 1) && next?.text === c) {
      to.atom += 1;
      to.char = 0;
    } else break;
  }
  const head = /^[^\p{L}\p{N}]*/u.exec(t)?.[0] ?? '';
  for (const c of Array.from(head).reverse()) {
    if (c === ' ') continue;
    if (letterAt(lines, from, -1) === c) from.char -= 1;
    else break;
  }
  return { from, to };
}

export interface Word {
  text: string;
  style: TextStyle;
  glued: boolean;
  url?: string | undefined;
}

const MARK = /^([•●▪■□◦○∙·‣►➢➤➔▸*✓✔✗✦★☆❖◆◇»\uF000-\uF0FF–—-]\uFE0F?|o|\(?\d{1,2}[.)]|[a-z]\))$/;
/** A line that opens with a bullet or number; its text starts at the second word. */
export const isMarked = (line: FlowLine | undefined) => {
  const [mark, next] = line?.atoms ?? [];
  if (!mark || !next || !MARK.test(mark.text)) return false;
  // "➢ text" needs no gap to be seen as a mark; "- text" and "1. text" do.
  return !/^[\p{L}\p{N}(–—-]/u.test(mark.text) || next.x - (mark.x + mark.width) > 0.15 * mark.style.size;
};

/** The gap that separates a line's text from what is set at the right of it, such as its dates. */
const TAB = 1.6;
/** Where the part at the right of a line starts, or the line's length when it has none. */
export function tailAt(line: FlowLine, right: number): number {
  for (let i = line.atoms.length - 1; i > 0; i--) {
    const a = line.atoms[i];
    const b = line.atoms[i - 1];
    if (a && b && a.x - (b.x + b.width) > a.style.size * TAB)
      return Math.abs(endOf(line.atoms) - right) < 6 || a.x > (right * 2) / 3 ? i : line.atoms.length;
  }
  return line.atoms.length;
}

/** The new text's words, each in the style of the word it replaces; new words look like their neighbour. */
function dressed(text: string, old: Word[]): Word[] {
  const next = text.split(/\s+/).filter(Boolean);
  const plain = old[0];
  if (!plain) return [];
  // Longest common run of words, so a bold name or a link inside the text keeps its look.
  const m = old.length;
  const n = next.length;
  const best = Array.from({ length: m + 1 }, () => new Array<number>(n + 1).fill(0));
  const get = (i: number, j: number) => best[i]?.[j] ?? 0;
  for (let i = m - 1; i >= 0; i--)
    for (let j = n - 1; j >= 0; j--) {
      const row = best[i];
      if (row)
        row[j] = old[i]?.text === next[j] ? get(i + 1, j + 1) + 1 : Math.max(get(i + 1, j), get(i, j + 1));
    }
  const usual = [...old].sort((a, b) => b.text.length - a.text.length)[0] ?? plain;
  const out: Word[] = [];
  let i = 0;
  let last: Word | undefined;
  for (let j = 0; j < n; j++) {
    while (i < m && old[i]?.text !== next[j] && get(i + 1, j) >= get(i, j + 1) && get(i + 1, j) > 0) i++;
    const same = i < m && old[i]?.text === next[j] ? old[i++] : undefined;
    const like = same ?? last ?? (i < m ? old[i] : undefined) ?? usual;
    const word: Word = { text: next[j] ?? '', style: like.style, glued: false, url: same?.url };
    out.push(word);
    last = same ?? last;
  }
  return out;
}

const wordsOf = (atoms: Atom[]): Word[] => {
  const out: Word[] = [];
  for (const a of atoms) out.push({ text: a.text, style: a.style, glued: a.glued, url: a.url });
  return out;
};

export interface Setting {
  faces: Faces;
  flow: Flow;
}

const spaceOf = (faces: Faces, style: TextStyle) => widthOf(faces, style, ' ') || style.size * 0.25;

/** The distance between two lines of one paragraph: as elsewhere in the file at this size, or the usual 1.2. */
function leadingOf(flow: Flow, size: number): number {
  if (flow.leading) return size * flow.leading;
  const gaps = flow.lines
    .filter((l, i) => {
      const above = flow.lines[i - 1];
      return (
        above &&
        l.atoms.length > 0 &&
        Math.abs((l.atoms[0]?.style.size ?? 0) - size) < 0.6 &&
        l.gap < size * 1.7
      );
    })
    .map((l) => l.gap)
    .sort((a, b) => a - b);
  return gaps[Math.floor(gaps.length * 0.25)] ?? size * 1.2;
}

/** Sets words from `x`, further lines from `hang`, breaking before `right`. */
export function setWords(
  words: Word[],
  { faces, flow }: Setting,
  place: { x: number; hang: number; right: number; firstRight?: number; justify?: boolean },
  first: Pick<FlowLine, 'gap' | 'rules'>,
): FlowLine[] {
  const lines: FlowLine[] = [];
  let atoms: Atom[] = [];
  let x = place.x;
  const limit = () => (lines.length === 0 ? (place.firstRight ?? place.right) : place.right);
  const push = (last: boolean) => {
    if (atoms.length === 0) return;
    if (place.justify && !last) spread(atoms, limit());
    const size = atoms[0]?.style.size ?? 10;
    lines.push(lines.length === 0 ? { ...first, atoms } : { gap: leadingOf(flow, size), rules: [], atoms });
    atoms = [];
    x = place.hang;
  };
  words.forEach((w, i) => {
    const width = widthOf(faces, w.style, w.text);
    let lead = atoms.length > 0 && !w.glued ? spaceOf(faces, w.style) : 0;
    // A word and what is glued to it move to the next line together.
    let whole = width;
    for (let k = i + 1; words[k]?.glued; k++)
      whole += widthOf(faces, words[k]?.style ?? w.style, words[k]?.text ?? '');
    if (atoms.length > 0 && !w.glued && x + lead + whole > limit() + 0.6) {
      push(false);
      lead = 0;
    }
    const atom: Atom = {
      text: w.text,
      x: x + lead,
      width,
      dy: 0,
      style: w.style,
      glued: w.glued && atoms.length > 0,
    };
    if (w.url) atom.url = w.url;
    atoms.push(atom);
    x += lead + width;
  });
  push(true);
  // Rules under a heading stay under its last line.
  const [head] = lines;
  const end = lines[lines.length - 1];
  if (head && end && head !== end) {
    end.rules = head.rules;
    head.rules = [];
  }
  return lines;
}

function spread(atoms: Atom[], right: number) {
  const gaps = atoms.filter((a, i) => i > 0 && !a.glued).length;
  const room = right - endOf(atoms);
  if (gaps === 0 || room < 0 || room > atoms.length * 6) return;
  let shift = 0;
  atoms.forEach((a, i) => {
    if (i > 0 && !a.glued) shift += room / gaps;
    a.x += shift;
  });
}

/** Text whose lines end at one right edge, the last one aside. */
function isJustified(lines: FlowLine[], right: number) {
  const full = lines.slice(0, -1);
  return full.length > 0 && full.every((l) => Math.abs(endOf(l.atoms) - right) < 1.2);
}

const isCentred = (line: FlowLine, flow: Flow) => {
  const x = line.atoms[0]?.x ?? 0;
  const middle = (x + endOf(line.atoms)) / 2;
  return x > flow.left + 12 && Math.abs(middle - (flow.left + flow.right) / 2) < 8;
};

/** Replaces a stretch of text. An empty `text` takes the words out; lines left with nothing go too. */
export function replaceRange(set: Setting, range: Range, text: string): void {
  const { flow } = set;
  const { from, to } = range;
  const head = flow.lines[from.line];
  const last = flow.lines[to.line];
  if (!head || !last) return;
  const lines = flow.lines.slice(from.line, to.line + 1);
  const tail = tailAt(head, flow.right);

  // Inside the part set at the right, such as the dates: it stays flush right.
  if (from.line === to.line && from.atom >= tail) {
    const own = head.atoms.slice(tail);
    const end = endOf(head.atoms);
    const words = spliced(own, { ...from, atom: from.atom - tail }, { ...to, atom: to.atom - tail }, text);
    const [line] = setWords(words, set, { x: 0, hang: 0, right: Infinity }, { gap: 0, rules: [] });
    const width = line ? endOf(line.atoms) : 0;
    head.atoms = [
      ...head.atoms.slice(0, tail),
      ...(line?.atoms ?? []).map((a) => ({ ...a, x: a.x + end - width })),
    ];
    return;
  }

  const right = flow.right;
  const marked = isMarked(head);
  const start = marked ? 1 : 0;
  const x = head.atoms[start]?.x ?? flow.left;
  const second = lines[1]?.atoms[0]?.x;
  const hang = second ?? x;
  const centred = lines.every((l) => isCentred(l, flow));
  const justify = isJustified(lines, right);
  // All the words of the lines touched, without the bullet and without the dates at the right.
  const own: Atom[] = [];
  const at = (s: Spot) => {
    let k = 0;
    for (let l = from.line; l < s.line; l++) {
      const line = flow.lines[l];
      if (line) k += (l === from.line ? tail : line.atoms.length) - (l === from.line ? start : 0);
    }
    return { ...s, atom: k + s.atom - (s.line === from.line ? start : 0) };
  };
  lines.forEach((l, i) => own.push(...l.atoms.slice(i === 0 ? start : 0, i === 0 ? tail : undefined)));
  const words = spliced(own, at(from), at(to), text);
  if (words.length === 0) {
    removeLines(flow, from.line, to.line);
    return;
  }
  const beside = head.atoms.slice(tail);
  const firstRight = beside[0] ? beside[0].x - beside[0].style.size : right;
  const next = setWords(
    words,
    set,
    { x: centred ? flow.left : x, hang: centred ? flow.left : hang, right, firstRight, justify },
    {
      gap: head.gap,
      rules: last === head ? head.rules : [...head.rules, ...last.rules],
    },
  );
  if (centred)
    for (const l of next) {
      const shift = (flow.left + flow.right) / 2 - ((l.atoms[0]?.x ?? 0) + endOf(l.atoms)) / 2;
      l.atoms = l.atoms.map((a) => ({ ...a, x: a.x + shift }));
    }
  const [opening] = next;
  if (opening) opening.atoms = [...head.atoms.slice(0, start), ...opening.atoms, ...beside];
  flow.lines.splice(from.line, lines.length, ...next);
}

/** The words of a stretch with some of them changed, down to parts of a word. */
function spliced(atoms: Atom[], from: Spot, to: Spot, text: string): Word[] {
  const first = atoms[from.atom];
  const last = atoms[to.atom];
  if (!first || !last) return wordsOf(atoms);
  const before = first.text.slice(0, from.char);
  const after = last.text.slice(to.char + 1);
  const cut = atoms.slice(from.atom, to.atom + 1).map((a, i, all) => ({
    ...a,
    text: a.text.slice(i === 0 ? from.char : 0, i === all.length - 1 ? to.char + 1 : undefined),
  }));
  // A word split by a change of style counts as one word when the new text is matched to the old.
  const whole = cut.reduce<Word[]>((out, a) => {
    const prev = out[out.length - 1];
    if (a.glued && prev && out.length > 0) prev.text += a.text;
    else out.push({ text: a.text, style: a.style, glued: false, url: a.url });
    return out;
  }, []);
  const words =
    text === cut.map((a, i) => (i > 0 && !a.glued ? ' ' : '') + a.text).join('')
      ? wordsOf(cut)
      : dressed(text, whole);
  const out: Word[] = [...wordsOf(atoms.slice(0, from.atom))];
  if (before) out.push({ text: before, style: first.style, glued: first.glued, url: first.url });
  words.forEach((w, i) => out.push(i === 0 ? { ...w, glued: before ? true : first.glued } : w));
  if (after)
    out.push({ text: after, style: last.style, glued: words.length > 0 || Boolean(before), url: last.url });
  const rest = wordsOf(atoms.slice(to.atom + 1));
  const [lead] = rest;
  if (lead && words.length === 0 && !after) lead.glued = false;
  return [...out, ...rest];
}

/** Takes lines out; what follows moves up and keeps the space it had above it. */
export function removeLines(flow: Flow, from: number, to: number): void {
  const gone = flow.lines.slice(from, to + 1);
  flow.lines.splice(from, gone.length);
  const next = flow.lines[from];
  // The first line of the page, or the first under a heading, keeps the place of the one that went.
  const underHeading = (flow.lines[from - 1]?.rules.length ?? 0) > 0;
  if ((from === 0 || underHeading) && next?.rules.length === 0 && gone[0]) next.gap = gone[0].gap;
}
