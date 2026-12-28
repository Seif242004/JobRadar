import { glyphsOf, widthOf, type Faces } from '../page/fonts';
import type { Atom, Flow, FlowLine, Rule, TextStyle } from '../page/model';
import type { Block, Box, Para, Piece, Table } from './wordBlocks';
import type { Tab } from './wordStyles';

/** Sets a Word file's paragraphs on the page the way Word does: same breaks, tabs, spacing and rules. */

export interface Sheet {
  width: number;
  height: number;
  top: number;
  bottom: number;
  left: number;
  right: number;
  header: number;
  tab: number;
  /** Older files add the room under one paragraph to the room over the next. */
  addSpaces: boolean;
  /** Pages the file says it has. */
  pages: number;
}

interface Placed {
  y: number;
  atoms: Atom[];
  rules: Rule[];
}

type Word = Extract<Piece, { kind: 'word' }>;

export class WordPage {
  private readonly lines: Placed[] = [];

  constructor(
    private readonly faces: Faces,
    private readonly sheet: Sheet,
  ) {}

  private widthOf(p: Piece): number {
    if (p.kind === 'word') return widthOf(this.faces, p.style, p.text);
    if (p.kind === 'space') {
      const { face } = glyphsOf(this.faces, p.style, 'n');
      return (face.advance(face.glyph(32)) * p.style.size) / 1000;
    }
    return 0;
  }

  /** How far a line of this piece's font reaches above and below its baseline. */
  private reach(style: TextStyle) {
    const { face } = glyphsOf(this.faces, style, 'n');
    const s = style.size / 1000;
    return { up: (face.ascent + face.lineGap) * s, down: -face.descent * s };
  }

  /** Lays blocks between two edges from a height down, and returns where they end. */
  blocks(blocks: Block[], left: number, right: number, from: number): number {
    let y = from;
    /** Room asked for under the paragraph above: the larger of it and the next one's own counts. */
    let owed = 0;
    blocks.forEach((b, i) => {
      if (b.kind === 'table') {
        y = this.table(b, left, y + owed);
        owed = 0;
        return;
      }
      const near = (o: Block | undefined) => b.look.snug && o?.kind === 'para' && o.style === b.style;
      const above = near(blocks[i - 1]) ? 0 : (b.look.before ?? 0);
      y = this.para(b, left, right, y + (this.sheet.addSpaces ? owed + above : Math.max(owed, above)));
      owed = near(blocks[i + 1]) ? 0 : (b.look.after ?? 0);
    });
    return y + owed;
  }

  private table(t: Table, left: number, from: number): number {
    let y = from;
    for (const row of t.rows) {
      let end = y + row.height;
      for (const c of row.cells)
        end = Math.max(end, this.blocks(c.blocks, left + c.x, left + c.x + c.width, y));
      for (const c of row.cells) {
        const rule = (edge: typeof c.top, at: number) => {
          if (edge) this.rule(at, left + c.x, c.width, edge.width, edge.color);
        };
        rule(c.top, y);
        rule(c.bottom, end);
      }
      y = end;
    }
    return y;
  }

  private rule(y: number, x: number, width: number, thickness: number, color: string) {
    this.lines.push({ y, atoms: [], rules: [{ x, width, dy: 0, thickness, color }] });
  }

  private box(b: Box, left: number, right: number, from: number): number {
    const x = b.x === undefined ? left : b.x + (b.fromPage.x ? 0 : left);
    const y = b.y === undefined ? from : b.y + (b.fromPage.y ? 0 : from);
    const end = b.width > 0 ? Math.min(x + b.width, this.sheet.width - 8) : right;
    if (b.line) {
      this.rule(y, x, end - x, b.line.width, b.line.color);
      return from;
    }
    // Word keeps a tenth of an inch free inside a box.
    const bottom = this.blocks(b.blocks, x + 7.2, end - 7.2, y + 3.6);
    return b.y === undefined ? bottom + 3.6 : from;
  }

  private para(p: Para, left: number, right: number, from: number): number {
    const { look } = p;
    let y = from;
    for (const b of p.boxes) y = this.box(b, left, right, y);
    const x = left + (look.left ?? 0);
    const end = right - (look.right ?? 0);
    const rows = this.wrap(p, left, x, x + (look.first ?? 0), end);
    // A paragraph that only holds a text box or a line takes no more room than its own mark.
    if (look.top) {
      this.rule(y - look.top.space, x, end - x, look.top.width, look.top.color);
    }
    for (const row of rows) {
      const set = row.pieces.flatMap((q) => (q.kind === 'break' ? [] : [q.style]));
      let up = 0;
      let down = 0;
      for (const style of set.length > 0 ? set : [p.mark]) {
        const r = this.reach(style);
        up = Math.max(up, r.up);
        down = Math.max(down, r.down);
      }
      const natural = up + down;
      // A plain number is in 240ths of a line, read above as twentieths of a point.
      const height =
        look.line === undefined
          ? natural
          : look.rule === 'auto'
            ? (natural * look.line) / 12
            : look.rule === 'exact'
              ? look.line
              : Math.max(natural, look.line);
      const base = y + height - (look.rule === 'exact' ? Math.min(down, height * 0.25) : down);
      if (row.atoms.length > 0) this.lines.push({ y: base, atoms: row.atoms, rules: row.rules });
      y += height;
    }
    if (look.bottom) {
      y += look.bottom.space;
      this.rule(y + look.bottom.width / 2, x, end - x, look.bottom.width, look.bottom.color);
      y += look.bottom.width;
    }
    return y;
  }

  /** Breaks a paragraph into lines and places its words along each. */
  private wrap(p: Para, margin: number, hang: number, first: number, end: number) {
    const rows: { atoms: Atom[]; rules: Rule[]; pieces: Piece[] }[] = [];
    const stops = [...(p.look.tabs ?? [])].filter((t) => !t.clear);
    // A hanging indent is a tab stop too: it is where a bullet's text starts.
    if (first < hang - 0.1) stops.push({ at: hang - margin, kind: 'left' });
    stops.sort((a, b) => a.at - b.at);
    const pieces: Piece[] = p.pieces.flatMap((q): Piece[] => (q.kind === 'word' ? atHyphens(q) : [q]));

    let row: { q: Word; x: number; width: number; glued: boolean }[] = [];
    let spaces: { after: number; width: number }[] = [];
    let used: Piece[] = [];
    let x = first;
    let tabbed = false;
    let fixed = 0;
    const flush = (wrapped: boolean) => {
      const last = row[row.length - 1];
      const slack = last ? end - (last.x + last.width) : 0;
      const align = p.look.align;
      let shift = 0;
      if (!tabbed && align === 'center') shift = slack / 2;
      if (!tabbed && align === 'right') shift = slack;
      const gaps = spaces.filter((s) => s.after >= fixed && s.after < row.length - 1);
      const extra = align === 'justify' && wrapped && slack > 0 && gaps.length > 0 ? slack / gaps.length : 0;
      const placed = row.map((w, i) => ({
        ...w,
        x: w.x + shift + extra * gaps.filter((s) => s.after < i).length,
      }));
      rows.push({ ...toAtoms(placed), pieces: used });
      row = [];
      spaces = [];
      used = [];
      x = hang;
      tabbed = false;
      fixed = 0;
    };

    for (let i = 0; i < pieces.length; i++) {
      const q = pieces[i];
      if (!q) continue;
      if (q.kind === 'break') {
        flush(false);
        continue;
      }
      if (q.kind === 'space') {
        const width = this.widthOf(q);
        if (row.length > 0) spaces.push({ after: row.length - 1, width });
        used.push(q);
        x += width;
        continue;
      }
      if (q.kind === 'tab') {
        used.push(q);
        const rest = pieces.slice(i + 1);
        const stop = this.nextStop(stops, x - margin, end - margin);
        const until = rest.findIndex((r) => r.kind === 'tab' || r.kind === 'break');
        const run = (until < 0 ? rest : rest.slice(0, until)).slice();
        while (run[run.length - 1]?.kind === 'space') run.pop();
        const width = run.reduce((s, r) => s + this.widthOf(r), 0);
        const at = margin + stop.at;
        const start = stop.kind === 'right' ? at - width : stop.kind === 'center' ? at - width / 2 : at;
        x = Math.max(x, start);
        // Text after a tab stays where the tab put it, and is not stretched to the edge.
        if (stop.kind !== 'left') tabbed = true;
        fixed = row.length;
        continue;
      }
      // Letters with no space between them move to the next line together.
      let group = 0;
      for (let k = i; k < pieces.length; k++) {
        const r = pieces[k];
        if (r?.kind !== 'word') break;
        group += this.widthOf(r);
        if (r.text.endsWith('-') && r.text.length > 1) break;
      }
      const before = pieces[i - 1];
      const joined = before?.kind === 'word' && row.length > 0;
      const startsGroup = !joined || (before.text.endsWith('-') && before.text.length > 1);
      if (startsGroup && row.length > 0 && x + group > end + (tabbed ? 12 : 0.2)) flush(true);
      const width = this.widthOf(q);
      row.push({ q, x, width, glued: joined && row.length > 0 });
      used.push(q);
      x += width;
    }
    flush(false);
    return rows;
  }

  private nextStop(stops: Tab[], x: number, end: number): Tab {
    const own = stops.find((t) => t.at > x + 0.5);
    if (own) return own;
    const at = (Math.floor((x + 0.5) / this.sheet.tab) + 1) * this.sheet.tab;
    return { at: Math.min(at, Math.max(x, end)), kind: 'left' };
  }

  /** The page as lines from top to bottom; words of table cells at one height share a line. */
  flow(end: number): Flow {
    const sorted = [...this.lines].sort((a, b) => a.y - b.y);
    const merged: Placed[] = [];
    for (const l of sorted) {
      const last = merged[merged.length - 1];
      if (l.atoms.length === 0) {
        // A ruled line belongs to the text above it, or to the first text below.
        const rules = l.rules;
        if (last && last.atoms.length > 0) last.rules.push(...rules.map((r) => ({ ...r, dy: l.y - last.y })));
        else merged.push({ ...l, rules });
      } else if (last && last.atoms.length > 0 && l.y - last.y < 1.5) {
        last.atoms.push(...l.atoms);
        last.rules.push(...l.rules);
      } else if (last?.atoms.length === 0) {
        last.rules = [...last.rules.map((r) => ({ ...r, dy: last.y - l.y })), ...l.rules];
        last.atoms = l.atoms;
        last.y = l.y;
      } else merged.push({ ...l, atoms: [...l.atoms], rules: [...l.rules] });
    }
    let y = 0;
    const lines: FlowLine[] = merged
      .filter((l) => l.atoms.length > 0)
      .map((l) => {
        const gap = l.y - y;
        y = l.y;
        return { atoms: l.atoms.sort((a, b) => a.x - b.x), rules: l.rules, gap };
      });
    const room = this.sheet.height - this.sheet.top - this.sheet.bottom;
    return {
      pageWidth: this.sheet.width,
      pageHeight: this.sheet.height,
      left: this.sheet.left,
      right: this.sheet.width - this.sheet.right,
      bottom: this.sheet.height - this.sheet.bottom,
      pages: this.sheet.pages || Math.max(1, Math.ceil((end - this.sheet.top) / room)),
      lines,
    };
  }
}

/** "full-stack" may break after its hyphen; a date or a phone number may not. */
function atHyphens(q: Word): Word[] {
  if (!/\p{L}-\p{L}/u.test(q.text) || q.url) return [q];
  return q.text.split(/(?<=\p{L}-)(?=\p{L})/u).map((text) => ({ ...q, text }));
}

const sameLook = (a: TextStyle, b: TextStyle) =>
  a.font === b.font && a.bold === b.bold && a.italic === b.italic && a.size === b.size && a.color === b.color;

function toAtoms(row: { q: Word; x: number; width: number; glued: boolean }[]) {
  const atoms: Atom[] = [];
  const rules: Rule[] = [];
  for (const { q, x, width, glued } of row) {
    const last = atoms[atoms.length - 1];
    if (last && glued && sameLook(last.style, q.style) && last.url === q.url && last.dy === q.raise) {
      last.text += q.text;
      last.width += width;
    } else atoms.push({ text: q.text, x, width, dy: q.raise, style: q.style, glued, url: q.url });
    if (q.line) {
      const under = rules[rules.length - 1];
      const dy = q.style.size * 0.12;
      if (under && x - (under.x + under.width) < q.style.size * 0.6) under.width = x + width - under.x;
      else rules.push({ x, width, dy, thickness: q.style.size * 0.05, color: q.style.color });
    }
  }
  return { atoms, rules };
}
