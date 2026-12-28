import type { TextStyle } from '../page/model';
import {
  attr,
  edgeOf,
  kid,
  kids,
  pt,
  textStyle,
  type Edge,
  type ParaLook,
  type RunLook,
  type WordStyles,
} from './wordStyles';

/** A Word file's text as paragraphs, tables and text boxes, ready to be laid out. */

export type Piece =
  | { kind: 'word'; text: string; style: TextStyle; url: string | undefined; line: boolean; raise: number }
  | { kind: 'space'; style: TextStyle }
  | { kind: 'tab'; style: TextStyle }
  | { kind: 'break' };

export interface Para {
  kind: 'para';
  look: ParaLook;
  style: string;
  /** The look of the paragraph's own end mark, which sets the height of an empty one. */
  mark: TextStyle;
  pieces: Piece[];
  boxes: Box[];
}

export interface Box {
  /** From the page, or from the paragraph it hangs on; undefined when it runs in the text. */
  x: number | undefined;
  y: number | undefined;
  fromPage: { x: boolean; y: boolean };
  width: number;
  /** A drawn line instead of text. */
  line: Edge | null;
  blocks: Block[];
}

export interface Cell {
  x: number;
  width: number;
  top: Edge | null;
  bottom: Edge | null;
  blocks: Block[];
}

export interface Table {
  kind: 'table';
  rows: { height: number; cells: Cell[] }[];
}

export type Block = Para | Table;

/** Marks from Word's picture fonts, which mean nothing in any other font. */
const MARKS: Record<number, string> = {
  0xb7: '•',
  0xa7: '▪',
  0x6e: '▪',
  0xfc: '✔',
  0xfe: '✔',
  0xd8: '➢',
  0xe0: '➔',
  0xe8: '➔',
  0xab: '★',
  0x2a: '✉',
  0x28: '☎',
};
export function markFor(text: string, font: string | undefined): string {
  const picture = /symbol|wingdings|webdings/i.test(font ?? '');
  return Array.from(text, (c) => {
    const code = c.codePointAt(0) ?? 0;
    if (code >= 0xf000 && code <= 0xf0ff) return MARKS[code - 0xf000] ?? '•';
    if (picture && code < 0x100 && code !== 0x20) return MARKS[code] ?? '•';
    return c === 'o' && /courier/i.test(font ?? '') ? '◦' : c;
  }).join('');
}

const EMU = 12700;
const LETTERS = 'abcdefghijklmnopqrstuvwxyz';
const roman = (n: number) =>
  (
    [
      [10, 'x'],
      [9, 'ix'],
      [5, 'v'],
      [4, 'iv'],
      [1, 'i'],
    ] as const
  ).reduce(({ left, out }, [v, s]) => ({ left: left % v, out: out + s.repeat(Math.floor(left / v)) }), {
    left: n,
    out: '',
  }).out;

function numeral(n: number, format: string): string {
  if (/letter/i.test(format)) {
    const l = LETTERS[(n - 1) % 26] ?? 'a';
    return format.startsWith('upper') ? l.toUpperCase() : l;
  }
  if (/roman/i.test(format)) return format.startsWith('upper') ? roman(n).toUpperCase() : roman(n);
  return String(n);
}

const pieceWord = (text: string, look: RunLook, url: string | undefined): Piece => {
  const style = textStyle(look);
  const shown = look.caps ? text.toUpperCase() : text;
  const raise = look.raise ? (look.raise === 'superscript' ? -0.33 : 0.14) * style.size : 0;
  return {
    kind: 'word',
    text: shown,
    style: look.raise ? { ...style, size: Math.round(style.size * 6.5) / 10 } : style,
    url,
    line: look.underline ?? false,
    raise,
  };
};

export class WordReader {
  private readonly counts = new Map<string, number[]>();
  /** An open HYPERLINK field: its words follow in later runs. */
  private field: { code: string; shown: boolean } | null = null;

  constructor(
    private readonly styles: WordStyles,
    private readonly links: ReadonlyMap<string, string>,
  ) {}

  blocks(root: Element | null): Block[] {
    const out: Block[] = [];
    for (const el of Array.from(root?.children ?? [])) {
      if (el.localName === 'p') out.push(this.para(el));
      else if (el.localName === 'tbl') out.push(this.table(el));
      else if (el.localName === 'sdt') out.push(...this.blocks(kid(el, 'sdtContent')));
      else if (['ins', 'smartTag', 'customXml'].includes(el.localName)) out.push(...this.blocks(el));
    }
    return out;
  }

  private para(p: Element): Para {
    const { look, run, mark, style, level } = this.styles.para(p);
    const para: Para = { kind: 'para', look, style, mark: textStyle(mark), pieces: [], boxes: [] };
    this.inline(p, run, undefined, para);
    const full = para.pieces.some((x) => x.kind === 'word');
    if (level && look.list && full) {
      const text = this.marker(look.list, level.format, level.text, level.start);
      if (text) {
        const base = this.styles.mark(mark, level);
        const picture = /symbol|wingdings|webdings|courier/i.test(level.run.font ?? '');
        // Word's own dots come from a font of pictures, where they are larger than a text font's.
        const own = picture ? { ...base, font: 'Symbol' } : base;
        para.pieces.unshift(
          pieceWord(markFor(text, level.run.font), { ...own, underline: false }, undefined),
          ...(level.suffix === 'nothing'
            ? []
            : [{ kind: level.suffix === 'space' ? 'space' : 'tab', style: para.mark } as Piece]),
        );
      }
    }
    return para;
  }

  private marker(list: { id: string; level: number }, format: string, text: string, start: number): string {
    if (format === 'none') return '';
    const counts = this.counts.get(list.id) ?? [];
    this.counts.set(list.id, counts);
    counts[list.level] = (counts[list.level] ?? start - 1) + 1;
    counts.length = list.level + 1;
    if (format === 'bullet') return text;
    return text.replace(/%(\d)/g, (_, d: string) => numeral(counts[Number(d) - 1] ?? 1, format));
  }

  private inline(el: Element, base: RunLook, url: string | undefined, para: Para) {
    for (const c of Array.from(el.children)) {
      switch (c.localName) {
        case 'r':
          this.run(c, base, url, para);
          break;
        case 'hyperlink':
          this.inline(c, base, this.links.get(attr(c, 'id') ?? '') ?? url, para);
          break;
        case 'fldSimple':
          this.inline(c, base, linkIn(attr(c, 'instr') ?? '') ?? url, para);
          break;
        case 'sdt':
          this.inline(kid(c, 'sdtContent') ?? c, base, url, para);
          break;
        case 'ins':
        case 'smartTag':
        case 'customXml':
        case 'dir':
        case 'bdo':
          this.inline(c, base, url, para);
          break;
        default:
      }
    }
  }

  private run(r: Element, base: RunLook, url: string | undefined, para: Para) {
    const rPr = kid(r, 'rPr');
    const look = this.styles.run(base, rPr);
    const style = textStyle(look);
    const add = (text: string) => {
      const link = url ?? (this.field?.shown ? linkIn(this.field.code) : undefined);
      for (const part of text.split(/([ \t\n\r]+)/)) {
        if (!part) continue;
        if (/^[ \t\n\r]+$/.test(part)) for (const _ of part) para.pieces.push({ kind: 'space', style });
        else para.pieces.push(pieceWord(part, look, link));
      }
    };
    for (const c of Array.from(r.children)) {
      if (c.localName === 'fldChar') {
        const kind = attr(c, 'fldCharType');
        if (kind === 'begin') this.field = { code: '', shown: false };
        else if (kind === 'separate' && this.field) this.field.shown = true;
        else if (kind === 'end') this.field = null;
      } else if (c.localName === 'instrText') {
        if (this.field) this.field.code += c.textContent;
      } else if (c.localName === 'AlternateContent') this.drawing(kid(c, 'Choice') ?? c, para);
      else if (c.localName === 'drawing' || c.localName === 'pict') this.drawing(c, para);
      else if (look.hidden) continue;
      else if (c.localName === 't') add(markFor(c.textContent, look.font));
      else if (c.localName === 'sym')
        add(
          markFor(
            String.fromCodePoint(0xf000 | (parseInt(attr(c, 'char') ?? 'B7', 16) & 0xff)),
            attr(c, 'font') ?? undefined,
          ),
        );
      else if (c.localName === 'tab') para.pieces.push({ kind: 'tab', style });
      else if (c.localName === 'noBreakHyphen') add('-');
      else if (c.localName === 'br' || c.localName === 'cr') {
        if (attr(c, 'type') !== 'page' && attr(c, 'type') !== 'column') para.pieces.push({ kind: 'break' });
      }
    }
  }

  /** Text boxes and ruled lines. Pictures are left out: no hiring system reads them. */
  private drawing(el: Element, para: Para) {
    const boxes = Array.from(el.getElementsByTagNameNS('*', 'txbxContent')).filter(
      (b) => !b.parentElement?.closest('*|txbxContent'),
    );
    const anchor = el.getElementsByTagNameNS('*', 'anchor')[0];
    const extent = Number(attr(el.getElementsByTagNameNS('*', 'extent')[0], 'cx') ?? 0) / EMU;
    const place = (axis: 'positionH' | 'positionV') => {
      const pos = kid(anchor, axis);
      const at = kid(pos, 'posOffset')?.textContent;
      return { at: at ? Number(at) / EMU : undefined, page: attr(pos, 'relativeFrom') === 'page' };
    };
    const h = place('positionH');
    const v = place('positionV');
    const from = { x: h.at, y: v.at, fromPage: { x: h.page, y: v.page }, width: extent };
    for (const b of boxes) para.boxes.push({ ...from, line: null, blocks: this.blocks(b) });
    if (boxes.length > 0) return;
    const shape = attr(el.getElementsByTagNameNS('*', 'prstGeom')[0], 'prst');
    const ruled = Array.from(el.getElementsByTagNameNS('*', 'rect')).some((r) => attr(r, 'hr') === 't');
    if (ruled || shape === 'line' || shape === 'straightConnector1')
      para.boxes.push({
        ...from,
        line: { width: 0.75, space: 0, color: '#000000' },
        width: ruled ? 0 : extent,
        blocks: [],
      });
  }

  private table(tbl: Element): Table {
    const grid = kids(kid(tbl, 'tblGrid'), 'gridCol').map((g) => pt(attr(g, 'w')) ?? 0);
    const pr = kid(tbl, 'tblPr');
    const margins = kid(pr, 'tblCellMar');
    const side = (el: Element | null, ...names: string[]) =>
      names.map((n) => pt(attr(kid(el, n), 'w'))).find((w) => w !== undefined);
    const left = side(margins, 'left', 'start') ?? 5.4;
    const right = side(margins, 'right', 'end') ?? 5.4;
    const indent = pt(attr(kid(pr, 'tblInd'), 'w')) ?? 0;
    const borders = kid(pr, 'tblBorders');
    const trs = kids(tbl, 'tr').concat(kids(tbl, 'sdt').flatMap((s) => kids(kid(s, 'sdtContent'), 'tr')));
    const rows = trs.map((tr, i) => {
      let col = Number(attr(kid(kid(tr, 'trPr'), 'gridBefore'), 'val') ?? 0);
      const cells = kids(tr, 'tc')
        .concat(kids(tr, 'sdt').flatMap((s) => kids(kid(s, 'sdtContent'), 'tc')))
        .map((tc): Cell => {
          const tcPr = kid(tc, 'tcPr');
          const span = Number(attr(kid(tcPr, 'gridSpan'), 'val') ?? 1);
          const x = grid.slice(0, col).reduce((s, w) => s + w, 0);
          const own = grid.slice(col, col + span).reduce((s, w) => s + w, 0);
          const width = own || (pt(attr(kid(tcPr, 'tcW'), 'w')) ?? 200);
          col += span;
          const mar = kid(tcPr, 'tcMar');
          const l = side(mar, 'left', 'start') ?? left;
          const edges = kid(tcPr, 'tcBorders');
          const top = edgeOf(kid(edges, 'top')) ?? edgeOf(kid(borders, i === 0 ? 'top' : 'insideH'));
          const bottom =
            edgeOf(kid(edges, 'bottom')) ?? edgeOf(kid(borders, i === trs.length - 1 ? 'bottom' : 'insideH'));
          return {
            // A table starts a cell's margin left of the text, so that its words line up with the page's.
            x: indent - left + x + l,
            width: width - l - (side(mar, 'right', 'end') ?? right),
            top: i === 0 ? (top ?? null) : null,
            bottom: bottom ?? null,
            blocks: this.blocks(tc),
          };
        });
      return { height: pt(attr(kid(kid(tr, 'trPr'), 'trHeight'), 'val')) ?? 0, cells };
    });
    return { kind: 'table', rows };
  }
}

const linkIn = (code: string) => /HYPERLINK\s+"([^"]+)"/i.exec(code)?.[1];

/** Every look the words are set in, so their fonts can be loaded first. */
export function stylesOfBlocks(blocks: Block[]): TextStyle[] {
  return blocks.flatMap((b) =>
    b.kind === 'table'
      ? b.rows.flatMap((r) => r.cells.flatMap((c) => stylesOfBlocks(c.blocks)))
      : [
          b.mark,
          ...b.pieces.flatMap((p) => (p.kind === 'break' ? [] : [p.style])),
          ...b.boxes.flatMap((x) => stylesOfBlocks(x.blocks)),
        ],
  );
}
