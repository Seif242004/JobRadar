/**
 * A CV's pages as what is drawn on them: words with their place, font, size and colour, and the lines
 * under headings. Read from the uploaded PDF (readPage.ts), changed in place (editFlow.ts) and written
 * out again (writePdf.ts), so a corrected CV keeps the look of the file it came from.
 *
 * All measures are in points, y growing down from the top of the page.
 */

export interface TextStyle {
  /** The font's name in the file ("Calibri-Bold"); fonts.ts finds the open font that stands in for it. */
  font: string;
  bold: boolean;
  italic: boolean;
  serif: boolean;
  size: number;
  /** "#rrggbb" */
  color: string;
}

/** A word, or part of one where the style changes inside it. */
export interface Atom {
  text: string;
  x: number;
  width: number;
  /** How far above (negative) or below the line's baseline, for superscripts. */
  dy: number;
  style: TextStyle;
  /** Follows the atom before it without a space. */
  glued: boolean;
  url?: string;
}

/** A thin line or bar, placed from the baseline of the text line it belongs to. */
export interface Rule {
  x: number;
  width: number;
  dy: number;
  thickness: number;
  color: string;
}

export interface FlowLine {
  atoms: Atom[];
  rules: Rule[];
  /** From the baseline of the line above; for the first line, from the top of the page. */
  gap: number;
}

/** The whole CV as one column of lines; pages are cut again when it is drawn. */
export interface Flow {
  pageWidth: number;
  pageHeight: number;
  /** Where the body text starts and ends across the page. */
  left: number;
  right: number;
  /** The lowest baseline a page may use. */
  bottom: number;
  /** Pages the file had. */
  pages: number;
  /** From one line of a paragraph to the next, in type sizes, on a page set here; a file's own is measured. */
  leading?: number;
  lines: FlowLine[];
}

/** What stands in the way of keeping a file's layout, and costs points in the review. */
export interface LayoutProblems {
  /** Text side by side in columns, which many systems read across. */
  columns: boolean;
  /** A photo or other picture. */
  picture: boolean;
  /** Coloured panels behind the text. */
  panels: boolean;
  /** The smallest size body text is set in. */
  smallest: number;
  pages: number;
}

export interface PageRead {
  flow: Flow;
  problems: LayoutProblems;
}

/** The atoms as text: a space between words, none inside one. */
export const lineText = (atoms: Atom[]) =>
  atoms.map((a, i) => (i > 0 && !a.glued ? ' ' : '') + a.text).join('');

export const endOf = (atoms: Atom[]) => atoms.reduce((m, a) => Math.max(m, a.x + a.width), 0);
