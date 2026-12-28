import { gutterOf } from '../columns';
import { headingOf } from '../parse';
import type { Atom, Flow, FlowLine, PageRead, Rule, TextStyle } from './model';

/**
 * Reads what a PDF draws. pdf.js gives the drawing commands; following them says where every word stands,
 * in which font, size and colour, and where the lines under the headings are, which its plain text does not.
 */

type Matrix = [number, number, number, number, number, number];

interface Glyph {
  unicode: string;
  width: number;
  isSpace?: boolean;
}

/** The parts of pdf.js used here, so tests can pass its Node build. */
export interface DrawnDoc {
  numPages: number;
  getPage(n: number): Promise<DrawnPage>;
}
interface DrawnPage {
  view: number[];
  getOperatorList(): Promise<{ fnArray: number[]; argsArray: unknown[] }>;
  getAnnotations(): Promise<unknown[]>;
  commonObjs: { has(id: string): boolean; get(id: string): unknown };
}

const mul = (a: Matrix, b: Matrix): Matrix => [
  a[0] * b[0] + a[1] * b[2],
  a[0] * b[1] + a[1] * b[3],
  a[2] * b[0] + a[3] * b[2],
  a[2] * b[1] + a[3] * b[3],
  a[4] * b[0] + a[5] * b[2] + b[4],
  a[4] * b[1] + a[5] * b[3] + b[5],
];
const at = (m: Matrix, x: number, y: number): [number, number] => [
  x * m[0] + y * m[2] + m[4],
  x * m[1] + y * m[3] + m[5],
];
const IDENTITY: Matrix = [1, 0, 0, 1, 0, 0];

interface State {
  ctm: Matrix;
  fill: string;
  stroke: string;
  lineWidth: number;
  font: string;
  size: number;
  charSpace: number;
  wordSpace: number;
  scale: number;
  leading: number;
  rise: number;
  mode: number;
}

interface Piece extends Atom {
  y: number;
}
interface Bar {
  x: number;
  y: number;
  width: number;
  height: number;
  color: string;
}
interface Drawn {
  pieces: Piece[];
  bars: Bar[];
  panels: Bar[];
  pictures: Bar[];
}

/** Symbol and Wingdings bullets come out as private characters; these are what they look like. */
const SYMBOLS: Record<string, string> = {
  '\uf0b7': '•',
  '\uf0a7': '▪',
  '\uf076': '•',
  '\uf0d8': '•',
  '\uf0fc': '•',
  '\u00ad': '-',
};
const seen = (text: string) =>
  Array.from(text.normalize('NFKC'))
    .map((c) => SYMBOLS[c] ?? c)
    .join('')
    .replace(/\p{Co}/gu, '•');

const BOLD = /bold|black|heavy|semibold|demi|cmbx|\bbx|-bd|,bd/i;
const ITALIC = /italic|oblique|cmti|cmsl|-it\b|slanted/i;

const isPair = (a: unknown): a is unknown[] => Array.isArray(a);
const word = (v: unknown) => (typeof v === 'string' ? v : '');
const num = (v: unknown, or = 0) => (typeof v === 'number' && Number.isFinite(v) ? v : or);
const hex = (v: unknown) =>
  typeof v === 'string' && /^#[0-9a-f]{6}$/i.test(v) ? v.toLowerCase() : '#000000';

async function drawn(page: DrawnPage, ops: Record<string, number>): Promise<Drawn> {
  const [x0 = 0, , , y1 = 0] = page.view;
  const { fnArray, argsArray } = await page.getOperatorList();
  const out: Drawn = { pieces: [], bars: [], panels: [], pictures: [] };
  const top = (y: number) => y1 - y;
  let s: State = {
    ctm: IDENTITY,
    fill: '#000000',
    stroke: '#000000',
    lineWidth: 1,
    font: '',
    size: 0,
    charSpace: 0,
    wordSpace: 0,
    scale: 1,
    leading: 0,
    rise: 0,
    mode: 0,
  };
  const stack: State[] = [];
  let text: Matrix = IDENTITY;
  let line: Matrix = IDENTITY;
  const fonts = new Map<string, { name: string; serif: boolean; unit: number }>();
  const fontOf = (id: string) => {
    let f = fonts.get(id);
    if (!f) {
      const o = page.commonObjs.has(id) ? page.commonObjs.get(id) : null;
      const read = (k: string) =>
        typeof o === 'object' && o !== null && k in o ? (o as Record<string, unknown>)[k] : null;
      f = {
        name: word(read('name')).replace(/^[A-Z]{6}\+/, ''),
        serif: read('isSerifFont') === true,
        // How wide one unit of a letter's width is; a thousandth of the size in most fonts.
        unit: num(isPair(read('fontMatrix')) ? (read('fontMatrix') as unknown[])[0] : null, 0.001),
      };
      fonts.set(id, f);
    }
    return f;
  };

  const show = (glyphs: unknown[]) => {
    const f = fontOf(s.font);
    const m = mul(text, s.ctm);
    const size = Math.abs(s.size) * Math.hypot(m[2], m[3]);
    const across = Math.hypot(m[0], m[1]);
    // Text set on its side or upside down is decoration, not part of the CV's lines.
    const level = Math.abs(m[1]) < 0.01 * across && m[0] > 0;
    const style: TextStyle = {
      font: f.name,
      bold: BOLD.test(f.name),
      italic: ITALIC.test(f.name),
      serif: f.serif,
      size: Math.round(size * 100) / 100,
      color: s.fill,
    };
    let x = 0;
    let word = '';
    let from = 0;
    const flush = () => {
      if (word && s.mode !== 3 && level) {
        const [px, py] = at(m, from * s.scale, s.rise);
        const width = (x - from) * s.scale * across;
        out.pieces.push({ text: word, x: px - x0, y: top(py), width, dy: 0, style, glued: false });
      }
      word = '';
    };
    for (const g of glyphs) {
      if (typeof g === 'number') {
        const shift = (-g / 1000) * s.size;
        // A wide shift is how some programs write a space.
        if (shift > s.size * 0.18) flush();
        x += shift;
        continue;
      }
      if (typeof g !== 'object' || g === null) continue;
      const glyph = g as Glyph;
      const advance = glyph.width * f.unit * s.size + s.charSpace + (glyph.isSpace ? s.wordSpace : 0);
      const c = seen(glyph.unicode);
      if (!c.trim()) flush();
      else {
        if (!word) from = x;
        word += c;
      }
      x += advance;
      if (!c.trim()) from = x;
    }
    // The letter spacing after the last letter is no part of the word.
    flush();
    text = mul([1, 0, 0, 1, x * s.scale, 0], text);
  };

  const shape = (args: unknown[]) => {
    const paint = num(args[0], -1);
    const box = args[2];
    if (!box || !(Array.isArray(box) || ArrayBuffer.isView(box))) return;
    const [ax = 0, ay = 0, bx = 0, by = 0] = Array.from(box as ArrayLike<number>);
    const filled =
      paint === ops.fill || paint === ops.eoFill || paint === ops.fillStroke || paint === ops.eoFillStroke;
    const stroked = paint === ops.stroke || paint === ops.closeStroke;
    if (!filled && !stroked) return;
    const [x1, y1p] = at(s.ctm, ax, ay);
    const [x2, y2p] = at(s.ctm, bx, by);
    const w = Math.abs(x2 - x1);
    const h = Math.abs(y2p - y1p);
    const lw = s.lineWidth * Math.hypot(s.ctm[0], s.ctm[1]);
    const color = filled ? s.fill : s.stroke;
    if (color === '#ffffff') return;
    const bar: Bar = { x: Math.min(x1, x2) - x0, y: top(Math.max(y1p, y2p)), width: w, height: h, color };
    if (w > 20 && h < 3) out.bars.push({ ...bar, y: bar.y + h / 2, height: Math.max(h, stroked ? lw : 0.4) });
    else if (filled && w > 30 && h > 8) out.panels.push(bar);
    else if (filled && w > 1 && w < 7 && h < 7 && Math.abs(w - h) < 1.5) {
      // A bullet drawn as a dot. As text it can be read, copied and drawn again.
      const size = Math.min(12, h / 0.36);
      const style = { font: '', bold: false, italic: false, serif: false, size, color };
      out.pieces.push({
        text: '•',
        x: bar.x - size * 0.05,
        y: bar.y + h / 2 + size * 0.36,
        width: size * 0.35,
        dy: 0,
        style,
        glued: false,
      });
    }
  };

  for (let i = 0; i < fnArray.length; i++) {
    const op = fnArray[i];
    const raw = argsArray[i];
    const args: unknown[] = isPair(raw) ? raw : [];
    if (op === ops.save) stack.push({ ...s });
    else if (op === ops.restore) s = stack.pop() ?? s;
    else if (op === ops.transform) s = { ...s, ctm: mul(args.map((v) => num(v)) as Matrix, s.ctm) };
    else if (op === ops.paintFormXObjectBegin) {
      stack.push({ ...s });
      if (isPair(args[0])) s = { ...s, ctm: mul(args[0].map((v) => num(v)) as Matrix, s.ctm) };
    } else if (op === ops.paintFormXObjectEnd) s = stack.pop() ?? s;
    else if (op === ops.setFillRGBColor) s = { ...s, fill: hex(args[0]) };
    else if (op === ops.setStrokeRGBColor) s = { ...s, stroke: hex(args[0]) };
    else if (op === ops.setLineWidth) s = { ...s, lineWidth: num(args[0], 1) };
    else if (op === ops.beginText) text = line = IDENTITY;
    else if (op === ops.setFont) s = { ...s, font: String(args[0]), size: num(args[1]) };
    else if (op === ops.setCharSpacing) s = { ...s, charSpace: num(args[0]) };
    else if (op === ops.setWordSpacing) s = { ...s, wordSpace: num(args[0]) };
    else if (op === ops.setHScale) s = { ...s, scale: num(args[0], 100) / 100 };
    else if (op === ops.setLeading) s = { ...s, leading: -num(args[0]) };
    else if (op === ops.setTextRise) s = { ...s, rise: num(args[0]) };
    else if (op === ops.setTextRenderingMode) s = { ...s, mode: num(args[0]) };
    else if (op === ops.setTextMatrix) {
      const m =
        isPair(args[0]) || ArrayBuffer.isView(args[0])
          ? Array.from(args[0] as ArrayLike<number>)
          : args.map((v) => num(v));
      text = line = m as Matrix;
    } else if (op === ops.moveText) text = line = mul([1, 0, 0, 1, num(args[0]), num(args[1])], line);
    else if (op === ops.setLeadingMoveText) {
      s = { ...s, leading: num(args[1]) };
      text = line = mul([1, 0, 0, 1, num(args[0]), num(args[1])], line);
    } else if (op === ops.nextLine) text = line = mul([1, 0, 0, 1, 0, s.leading], line);
    else if (op === ops.showText && isPair(args[0])) show(args[0]);
    else if (op === ops.constructPath) shape(args);
    else if (
      op === ops.paintImageXObject ||
      op === ops.paintInlineImageXObject ||
      op === ops.paintImageMaskXObject
    ) {
      const [x, y] = at(s.ctm, 0, 0);
      const [x2, y2] = at(s.ctm, 1, 1);
      out.pictures.push({
        x: Math.min(x, x2) - x0,
        y: top(Math.max(y, y2)),
        width: Math.abs(x2 - x),
        height: Math.abs(y2 - y),
        color: '',
      });
    }
  }
  return out;
}

interface Row {
  y: number;
  size: number;
  atoms: Piece[];
}

/** Words that share a baseline, left to right. A small raised or lowered word stays with its line. */
function rows(pieces: Piece[]): Row[] {
  const out: Row[] = [];
  for (const p of [...pieces].sort((a, b) => a.y - b.y || a.x - b.x)) {
    const row = out.findLast((r) => Math.abs(r.y - p.y) < Math.max(r.size, p.style.size) * 0.38);
    if (row) {
      if (p.style.size > row.size * 1.05) {
        row.y = p.y;
        row.size = p.style.size;
      }
      row.atoms.push(p);
    } else out.push({ y: p.y, size: p.style.size, atoms: [p] });
  }
  for (const r of out) {
    r.atoms.sort((a, b) => a.x - b.x);
    r.atoms = joined(r.atoms.filter((_, i) => !twice(r.atoms, i))).map((a) => ({
      ...a,
      dy: Math.abs(a.y - r.y) < 0.3 ? 0 : a.y - r.y,
    }));
  }
  return out.sort((a, b) => a.y - b.y);
}

/** Bold faked by drawing a word twice, a hair apart. */
const twice = (atoms: Piece[], i: number) => {
  const a = atoms[i];
  const b = atoms[i - 1];
  return Boolean(a && b?.text === a.text && Math.abs(a.x - b.x) < 0.8 && Math.abs(a.y - b.y) < 0.8);
};

const sameStyle = (a: TextStyle, b: TextStyle) =>
  a.font === b.font && Math.abs(a.size - b.size) < 0.05 && a.color === b.color;

/** Puts back together the words a file draws in several goes. */
function joined(atoms: Piece[]): Piece[] {
  const out: Piece[] = [];
  for (const a of atoms) {
    const last = out[out.length - 1];
    const gap = last ? a.x - (last.x + last.width) : Infinity;
    const touching = Boolean(last) && gap < a.style.size * 0.12 && gap > -a.style.size * 0.5;
    if (last && touching && sameStyle(last.style, a.style) && last.url === a.url) {
      last.text += a.text;
      last.width = a.x + a.width - last.x;
    } else out.push({ ...a, glued: touching });
  }
  return out;
}

interface Link {
  url: string;
  rect: number[];
}
const linksOf = (annotations: unknown[]): Link[] =>
  annotations.flatMap((a) => {
    if (typeof a !== 'object' || a === null) return [];
    const { url, unsafeUrl, rect } = a as { url?: unknown; unsafeUrl?: unknown; rect?: unknown };
    const address = typeof url === 'string' ? url : typeof unsafeUrl === 'string' ? unsafeUrl : '';
    return /^(https?:|mailto:|tel:)/i.test(address) && Array.isArray(rect)
      ? [{ url: address, rect: rect as number[] }]
      : [];
  });

const median = (xs: number[]) => [...xs].sort((a, b) => a - b)[Math.floor(xs.length / 2)] ?? 0;

/** Reads up to four pages of an open document into one column of lines. */
export async function readPages(doc: DrawnDoc, ops: Record<string, number>): Promise<PageRead> {
  const lines: FlowLine[] = [];
  let width = 595;
  let height = 842;
  let bottom = 0;
  let columns = false;
  let picture = false;
  let panels = false;
  const count = Math.min(doc.numPages, 4);
  const sizes: number[] = [];
  for (let n = 1; n <= count; n++) {
    const page = await doc.getPage(n);
    const [x0 = 0, y0 = 0, x1 = 595, y1 = 842] = page.view;
    if (n === 1) [width, height] = [x1 - x0, y1 - y0];
    const [d, notes] = [await drawn(page, ops), await page.getAnnotations().catch(() => [])];
    for (const l of linksOf(notes)) {
      const [ax = 0, ay = 0, bx = 0, by = 0] = l.rect;
      for (const p of d.pieces) {
        const mid = p.x + x0 + p.width / 2;
        const y = y1 - p.y + p.style.size * 0.25;
        if (mid > Math.min(ax, bx) && mid < Math.max(ax, bx) && y > Math.min(ay, by) && y < Math.max(ay, by))
          p.url = l.url;
      }
    }
    const read = rows(d.pieces);
    for (const r of read) for (const a of r.atoms) sizes.push(...Array.from(a.text, () => a.style.size));
    columns ||= inColumns(read, width);
    picture ||= d.pictures.some((p) => p.width > 30 && p.height > 30);
    panels ||= d.panels.some((p) => p.width > 60 && p.height > 60 && p.height < height * 0.98);
    const usual = median(
      read
        .slice(1)
        .map((r, i) => r.y - (read[i]?.y ?? r.y))
        .filter((g) => g > 4),
    );
    read.forEach((r, i) => {
      const above = read[i - 1];
      lines.push({
        gap: above ? r.y - above.y : n === 1 ? r.y : usual || r.size * 1.2,
        atoms: r.atoms.map(({ y: _y, ...a }) => a),
        rules: [],
      });
      bottom = Math.max(bottom, r.y);
    });
    const first = lines.length - read.length;
    for (const b of d.bars) {
      // A line belongs to the text it is drawn under, or to the text it is drawn over at the page's top.
      const i = read.findLastIndex((r) => r.y <= b.y + 1);
      const target = Math.max(i, 0);
      const line = lines[first + target];
      const row = read[target];
      if (!line || !row) continue;
      const rule: Rule = { x: b.x, width: b.width, dy: b.y - row.y, thickness: b.height, color: b.color };
      if (rule.dy < 24 && rule.dy > -24) line.rules.push(rule);
    }
  }
  const body = lines.slice(1).filter((l) => l.atoms.length > 0);
  const left = Math.min(...body.map((l) => l.atoms[0]?.x ?? Infinity), width);
  const right = Math.max(...body.flatMap((l) => l.atoms.map((a) => a.x + a.width)), 0);
  const margin = Math.max(24, Math.min(lines[0]?.gap ?? 40, 48) - 8);
  const flow: Flow = {
    pageWidth: width,
    pageHeight: height,
    left,
    right,
    bottom: Math.max(bottom, height - margin),
    pages: doc.numPages,
    lines,
  };
  const sorted = [...sizes].sort((a, b) => a - b);
  return {
    flow,
    problems: {
      columns,
      picture,
      panels,
      smallest: sorted[Math.floor(sorted.length * 0.05)] ?? 0,
      pages: doc.numPages,
    },
  };
}

/** A row's words, put together up to each wide gap. */
const stretches = (r: Row) => {
  const out: { from: number; to: number; text: string }[] = [];
  for (const a of r.atoms) {
    const last = out[out.length - 1];
    if (last && a.x - last.to < a.style.size * 1.5) {
      last.to = a.x + a.width;
      last.text += ` ${a.text}`;
    } else out.push({ from: a.x, to: a.x + a.width, text: a.text });
  }
  return out;
};

/** Two texts side by side on many lines, each with its own left edge: a sidebar, not dates on the right. */
function inColumns(read: Row[], width: number): boolean {
  const cells = read.map(stretches);
  // A table with the section names on the left is read across just the same.
  if (cells.filter((c) => c.length > 1 && c[0] && headingOf(c[0].text)).length >= 3) return true;
  const gutter = gutterOf(cells);
  if (gutter !== null) return gutter !== 'across';
  const starts = new Map<number, number>();
  for (const r of read) {
    r.atoms.forEach((a, i) => {
      const before = r.atoms[i - 1];
      const gap = before ? a.x - (before.x + before.width) : 0;
      if (before && gap > a.style.size * 1.5 && a.x > width * 0.2 && a.x < width * 0.72) {
        const key = Math.round(a.x / 4);
        starts.set(key, (starts.get(key) ?? 0) + 1);
      }
    });
  }
  return Math.max(0, ...starts.values()) >= Math.max(6, read.length * 0.18);
}
