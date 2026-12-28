/**
 * Reads the text of a PDF in the browser, line by line, so a CV can be turned into the editor's
 * fields without uploading it anywhere. pdf.js loads only when someone picks a file.
 *
 * Each line keeps what the parser needs beyond the words: where it starts and ends on the page
 * (indented lines are bullets, a line that reaches the right edge wrapped), whether it is bold, and
 * the targets of any hyperlinks on it, so "GitHub" in a header comes back as the real address.
 */

import { gutterOf } from './columns';
import { headingOf, type ResumeLine } from './parse';

export interface TextItem {
  str: string;
  transform: number[];
  width: number;
  height: number;
  fontName?: string;
  /** Set by {@link attachLinks} when the run sits inside a link annotation. */
  url?: string;
  /** Set from the font's name when it is known. */
  bold?: boolean;
}

export interface LinkBox {
  url: string;
  rect: number[];
}

/** The parts of a pdf.js document that the reader uses, so tests can pass the Node build. */
export interface PdfDoc {
  numPages: number;
  getPage(n: number): Promise<PdfPage>;
}
interface PdfPage {
  getTextContent(): Promise<{ items: unknown[] }>;
  getAnnotations(): Promise<unknown[]>;
  getOperatorList(): Promise<unknown>;
  commonObjs: { has(id: string): boolean; get(id: string): unknown };
}

/** With `across`, straight across the page, as a plain system reads it, whatever the columns. */
export async function pdfLines(file: File, across = false): Promise<ResumeLine[]> {
  const [pdfjs, worker] = await Promise.all([
    import('pdfjs-dist'),
    import('pdfjs-dist/build/pdf.worker.min.mjs?url'),
  ]);
  pdfjs.GlobalWorkerOptions.workerSrc = worker.default;
  // fontExtraProperties keeps each font's name, which is how bold text is told apart.
  const task = pdfjs.getDocument({ data: await file.arrayBuffer(), fontExtraProperties: true });
  try {
    const doc: PdfDoc = await task.promise;
    return await readDoc(doc, across);
  } finally {
    void task.destroy();
  }
}

/** Reads up to four pages of an open document into lines, in reading order. */
export async function readDoc(doc: PdfDoc, across = false): Promise<ResumeLine[]> {
  const lines: ResumeLine[] = [];
  for (let n = 1; n <= Math.min(doc.numPages, 4); n++) {
    const page = await doc.getPage(n);
    const [content, annotations] = await Promise.all([
      page.getTextContent(),
      page.getAnnotations().catch(() => []),
    ]);
    const items: TextItem[] = [];
    for (const item of content.items) if (isText(item)) items.push({ ...item });
    await markBold(page, items);
    lines.push(...toLines(attachLinks(items, linkBoxes(annotations)), across));
  }
  return lines;
}

const isText = (item: unknown): item is TextItem =>
  typeof item === 'object' && item !== null && 'str' in item && 'transform' in item;

const BOLD_FONT = /bold|black|heavy|semibold|demi|cmbx|\bbx/i;

/** Font names load with the drawing commands; when they cannot be read, nothing is marked bold. */
async function markBold(page: PdfPage, items: TextItem[]) {
  try {
    await page.getOperatorList();
  } catch {
    return;
  }
  const cache = new Map<string, boolean>();
  for (const item of items) {
    const id = item.fontName;
    if (!id) continue;
    let bold = cache.get(id);
    if (bold === undefined) {
      bold = false;
      try {
        const font = page.commonObjs.has(id) ? page.commonObjs.get(id) : null;
        const name = typeof font === 'object' && font !== null && 'name' in font ? font.name : null;
        bold = typeof name === 'string' && BOLD_FONT.test(name);
      } catch {
        // The font is not loaded; leave it as regular.
      }
      cache.set(id, bold);
    }
    item.bold = bold;
  }
}

/** Web and mail links from a page's annotations; other kinds of link are ignored. */
export function linkBoxes(annotations: unknown[]): LinkBox[] {
  const boxes: LinkBox[] = [];
  for (const a of annotations) {
    if (typeof a !== 'object' || a === null) continue;
    const { subtype, url, unsafeUrl, rect } = a as Record<string, unknown>;
    if (subtype !== 'Link' || !Array.isArray(rect) || rect.length !== 4) continue;
    const target = typeof url === 'string' ? url : typeof unsafeUrl === 'string' ? unsafeUrl : '';
    if (!/^(https?:|mailto:)/i.test(target)) continue;
    boxes.push({ url: target, rect: rect.map(Number) });
  }
  return boxes;
}

/**
 * Marks text with the address of the link drawn over it. pdf.js joins runs that touch into one item,
 * so a header like "+20 100 | me@x.com | GitHub" arrives whole while only "GitHub" is linked. Such an
 * item is cut at word boundaries, using typical letter widths to place each word, and every word is
 * matched with the link box that covers most of it.
 */
export function attachLinks(items: TextItem[], boxes: LinkBox[]): TextItem[] {
  if (!boxes.length) return items;
  const out: TextItem[] = [];
  for (const item of items) {
    const x0 = item.transform[4] ?? 0;
    const y = (item.transform[5] ?? 0) + (item.height || 10) * 0.35;
    const onLine = boxes.filter(
      ({ rect: [, y1 = 0, , y2 = 0] }) => y >= Math.min(y1, y2) - 1.5 && y <= Math.max(y1, y2) + 1.5,
    );
    const over = onLine.filter((b) => overlap(x0, x0 + item.width, b) > 0);
    if (!item.str.trim() || !over.length) {
      out.push(item);
      continue;
    }
    const whole = over.find((b) => overlap(x0, x0 + item.width, b) >= item.width * 0.8);
    if (whole && over.length === 1) {
      out.push({ ...item, url: whole.url });
      continue;
    }
    out.push(...splitByLinks(item, over));
  }
  return out;
}

const overlap = (a: number, b: number, { rect: [x1 = 0, , x2 = 0] }: LinkBox) =>
  Math.max(0, Math.min(b, Math.max(x1, x2)) - Math.max(a, Math.min(x1, x2)));

function splitByLinks(item: TextItem, boxes: LinkBox[]): TextItem[] {
  const x0 = item.transform[4] ?? 0;
  const widths = Array.from(item.str, letterWidth);
  const total = widths.reduce((a, b) => a + b, 0) || 1;
  const scale = item.width / total;
  // Words with the spaces and separators before them, so the pieces join back into the same text.
  const pieces: { str: string; from: number; to: number; url?: string }[] = [];
  let at = 0;
  let pos = x0;
  for (const m of item.str.matchAll(/[\s|•·,;]*[^\s|•·,;]+|[\s|•·,;]+$/g)) {
    const len = Array.from(m[0]).length;
    const w = widths.slice(at, at + len).reduce((a, b) => a + b, 0) * scale;
    const lead = /^[\s|•·,;]*/.exec(m[0])?.[0].length ?? 0;
    const leadW = widths.slice(at, at + lead).reduce((a, b) => a + b, 0) * scale;
    const word = { from: pos + leadW, to: pos + w };
    const best = boxes.map((b) => ({ b, o: overlap(word.from, word.to, b) })).sort((p, q) => q.o - p.o)[0];
    const url = best && best.o >= (word.to - word.from) * 0.5 ? best.b.url : undefined;
    const prev = pieces[pieces.length - 1];
    if (prev && prev.url === url) {
      prev.str += m[0];
      prev.to = pos + w;
    } else pieces.push({ str: m[0], from: pos, to: pos + w, url });
    at += len;
    pos += w;
  }
  return pieces.map((p) => ({
    ...item,
    str: p.str,
    width: p.to - p.from,
    transform: [...item.transform.slice(0, 4), p.from, item.transform[5] ?? 0],
    url: p.url,
  }));
}

// Helvetica's widths (thousandths of an em) for printable ASCII, a fair guess for most CV fonts.
const WIDTHS =
  '278278355556556889667191333333389584278333278278556556556556556556556556556556278278584584584556' +
  '1015667667722722667611778722278500667556833722778667778722667611722667944667667611278278278469556' +
  '333556556500556556278556556222222500222833556556556556333500278556500722500500500334260334584';
const ASCII_WIDTHS = (() => {
  const out: number[] = [];
  let i = 0;
  while (i < WIDTHS.length) {
    // Every width has three digits except @ (1015).
    const len = out.length === 32 ? 4 : 3;
    out.push(Number(WIDTHS.slice(i, i + len)));
    i += len;
  }
  return out;
})();
const letterWidth = (ch: string) => {
  const code = ch.charCodeAt(0);
  return code >= 32 && code <= 126 ? (ASCII_WIDTHS[code - 32] ?? 556) : 556;
};

const BULLET_GLYPH = /^(?:[•●▪◦‣∙·○■□➢➤➔►▸–\-*✓✔✗✦★☆❖◆◇»\uF000-\uF0FF]\uFE0F?|o)$/;

interface Row {
  y: number;
  items: TextItem[];
}

/**
 * Groups text runs into lines by their baseline, left to right. A gap wider than about two
 * characters becomes a tab, which is how right-aligned dates and places stay apart from the title.
 * A two-column page is read one column at a time.
 */
export function toLines(items: TextItem[], across = false): ResumeLine[] {
  // Whitespace runs are gaps, not text: dropping them lets a wide gap become a tab.
  const rows = groupRows(items.filter((i) => i.str.trim()).map(unspaced));
  if (across) return rows.map(lineOf).filter((l) => l.text);
  const table = sideHeadings(rows);
  if (table) return table.map(lineOf).filter((l) => l.text);
  const gutter = gutterOf(rows.map((r) => r.items.map((i) => ({ from: start(i), to: end(i), text: i.str }))));
  if (typeof gutter !== 'number') return rows.map(lineOf).filter((l) => l.text);

  // Rows that cross the gutter (a centred name, say) stay whole; the rest split into two columns.
  const before: ResumeLine[] = [];
  const left: ResumeLine[] = [];
  const right: ResumeLine[] = [];
  for (const row of rows) {
    if (row.items.some((i) => crosses(i, gutter))) {
      // Above the columns, short lines on the left belong to the page's top too.
      if (right.length) right.push(lineOf(row));
      else before.push(...left.splice(0), lineOf(row));
      continue;
    }
    const l = row.items.filter((i) => end(i) <= gutter);
    const r = row.items.filter((i) => start(i) >= gutter);
    if (l.length) left.push(lineOf({ y: row.y, items: l }));
    if (r.length) right.push(lineOf({ y: row.y, items: r }));
  }
  return [...before, ...left, ...right].filter((l) => l.text);
}

const start = (i: TextItem) => i.transform[4] ?? 0;
const end = (i: TextItem) => start(i) + i.width;
const crosses = (i: TextItem, x: number) => start(i) < x - 1 && end(i) > x + 1;

function groupRows(items: TextItem[]): Row[] {
  const rows: Row[] = [];
  for (const item of items) {
    const y = item.transform[5] ?? 0;
    const tolerance = Math.max(2, (item.height || 10) * 0.4);
    const row = rows.find((r) => Math.abs(r.y - y) <= tolerance);
    if (row) row.items.push(item);
    else rows.push({ y, items: [item] });
  }
  rows.sort((a, b) => b.y - a.y);
  for (const row of rows) row.items.sort((a, b) => start(a) - start(b));
  return rows;
}

/** "M A R K E T I N G", written with a space after every letter for looks, as the word it is. */
function unspaced(item: TextItem): TextItem {
  const str = item.str.trim();
  if (!/^(?:\p{L}\s+){3,}\p{L}$/u.test(str)) return item;
  const words = str.split(/\s{2,}/).map((w) => w.replace(/\s/g, ''));
  return { ...item, str: words.some((w) => w.length > 1) ? words.join(' ') : words.join('') };
}

/** The same, where the file draws each letter by itself: a wider gap is then the space between two words. */
function lettersJoined(items: TextItem[]): TextItem[] {
  const gaps = items.slice(1).map((i, k) => start(i) - start(items[k] ?? i));
  const usual = [...gaps].sort((a, b) => a - b)[Math.floor(gaps.length / 2)] ?? 0;
  const first = items[0];
  if (!first || items.length < 4 || !items.every((i) => /^\p{L}$/u.test(i.str.trim()))) return items;
  const str = items.map((i, k) => ((gaps[k - 1] ?? 0) > usual * 1.6 ? ' ' : '') + i.str.trim()).join('');
  return [{ ...first, str, width: end(items[items.length - 1] ?? first) - start(first) }];
}

/**
 * A table with the section names in its first column: "Education | BSc …". Each name becomes a line of its
 * own above what stands beside it. A name set over two lines ("Computer" / "Skills") is put together.
 */
function sideHeadings(rows: Row[]): Row[] | null {
  const cut = rows.map((row, i) => {
    const [first, second] = row.items;
    if (!first || !second || start(second) - end(first) < 12) return null;
    const under = rows[i + 1]?.items[0];
    if (headingOf(first.str)) return { name: first, x: start(second), taken: 0 };
    const both = under && Math.abs(start(under) - start(first)) < 3 ? `${first.str} ${under.str}` : '';
    return both && headingOf(both) && under
      ? { name: { ...first, str: both.replace(/\s+/g, ' ') }, x: start(second), taken: i + 1 }
      : null;
  });
  const found = cut.filter((c) => c !== null);
  const x = found[0]?.x ?? 0;
  if (found.length < 3 || found.some((c) => Math.abs(c.x - x) > 3)) return null;
  const taken = new Set(found.map((c) => c.taken).filter(Boolean));
  // In a real side column more than names stands there.
  const from = cut.findIndex(Boolean);
  const other = rows.filter(
    (r, i) => i > from && !cut[i] && !taken.has(i) && r.items.some((t) => end(t) < x),
  );
  if (other.length > found.length / 2) return null;
  return rows.flatMap((row, i) => {
    const c = cut[i];
    if (c)
      return [
        { y: row.y, items: [c.name] },
        { y: row.y, items: row.items.slice(1) },
      ];
    const items = taken.has(i) ? row.items.slice(1) : row.items;
    return items.length ? [{ y: row.y, items }] : [];
  });
}

function lineOf(row: Row): ResumeLine {
  const sorted = lettersJoined(row.items);
  let text = '';
  let prevEnd: number | null = null;
  let boldChars = 0;
  let chars = 0;
  let size = 0;
  const links: { text: string; url: string }[] = [];
  let textX: number | null = null;
  // The bold words the line opens with, until the first plain one.
  let strong = '';
  let mixed = false;
  for (const item of sorted) {
    const x = start(item);
    const charWidth = item.str.length ? item.width / item.str.length : 5;
    if (prevEnd !== null) {
      const gap = x - prevEnd;
      if (gap > Math.max(12, charWidth * 2.5)) text += '\t';
      else if (gap > charWidth * 0.2 && !text.endsWith(' ') && !item.str.startsWith(' ')) text += ' ';
    }
    text += item.str;
    prevEnd = x + item.width;
    const visible = item.str.trim();
    if (visible) {
      if (item.bold && !mixed) strong = `${strong} ${visible}`.trim();
      else if (!item.bold) mixed = true;
      chars += visible.length;
      if (item.bold) boldChars += visible.length;
      size = Math.max(size, item.height || Math.abs(item.transform[3] ?? 0));
      if (textX === null && !BULLET_GLYPH.test(visible)) textX = x;
    }
    const shown = visible.replace(/^[|•·,;\s]+|[|•·,;\s]+$/g, '');
    if (item.url && shown) {
      const last = links[links.length - 1];
      if (last?.url === item.url) last.text = `${last.text} ${shown}`;
      else links.push({ text: shown, url: item.url });
    }
  }
  const first = sorted[0];
  const last = sorted[sorted.length - 1];
  return {
    text: text.trim(),
    x: first ? start(first) : 0,
    textX: textX ?? (first ? start(first) : 0),
    right: last ? end(last) : 0,
    size,
    bold: chars > 0 && boldChars / chars > 0.6,
    ...(strong && mixed ? { strong } : {}),
    links,
  };
}
