import type { CvRenderRequest } from '@/api/tailoring';

/**
 * Draws a CV as a real PDF in the browser, for the demo, which has no server to do it.
 * The layout follows the server's Typst template (services/tailoring-service/.../typst/cv.typ):
 * A4, a centred upper-case name with one contact line, bold upper-case section titles over a rule,
 * "role · company" in bold with dates on the right, dash bullets and skill rows with a bold label.
 * It uses the PDF base fonts (Helvetica) with their real widths, so wrapping and right-aligned dates
 * land where a viewer draws them. A small footer marks every page as sample data.
 */

const PAGE_W = 595.28;
const PAGE_H = 841.89;
const LEFT = 45.4; // 1.6 cm, as in cv.typ
const RIGHT = PAGE_W - 45.4;
const TOP = 36.9; // 1.3 cm
const BOTTOM = 40;
const TEXT_W = RIGHT - LEFT;
const BODY = 10;
const LINE = 12.1;
const FOOTER = 'Sample CV made in the JobRadar demo. The person, companies and school are made up.';

/** Helvetica and Helvetica-Bold advance widths (per 1000 em) for ASCII 32 to 126, from the AFM files. */
const REGULAR = [
  278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278, 556, 556, 556, 556, 556,
  556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556, 1015, 667, 667, 722, 722, 667, 611, 778, 722, 278,
  500, 667, 556, 833, 722, 778, 667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469,
  556, 333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556, 556, 556, 333, 500,
  278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584,
];
const BOLD = [
  278, 333, 474, 556, 556, 889, 722, 238, 333, 333, 389, 584, 278, 333, 278, 278, 556, 556, 556, 556, 556,
  556, 556, 556, 556, 556, 333, 333, 584, 584, 584, 611, 975, 722, 722, 722, 722, 667, 611, 778, 722, 278,
  556, 722, 611, 833, 722, 778, 667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 333, 278, 333, 584,
  556, 333, 556, 611, 556, 611, 556, 333, 611, 611, 278, 278, 556, 278, 889, 611, 611, 611, 611, 389, 556,
  333, 611, 556, 778, 556, 556, 500, 389, 280, 389, 584,
];
/** WinAnsi characters outside ASCII that a CV uses, with their code and width. */
const EXTRA: Record<string, { code: number; w: number }> = {
  '\u2013': { code: 0x96, w: 556 }, // en dash
  '\u2014': { code: 0x97, w: 1000 }, // em dash
  '\u00B7': { code: 0xb7, w: 278 }, // middle dot
  '\u2022': { code: 0x95, w: 350 }, // bullet
  '\u2018': { code: 0x91, w: 222 },
  '\u2019': { code: 0x92, w: 222 },
  '\u201C': { code: 0x93, w: 333 },
  '\u201D': { code: 0x94, w: 333 },
  '\u2026': { code: 0x85, w: 1000 },
  '\u00E9': { code: 0xe9, w: 556 },
};

/** Keeps only characters the fonts can show. */
function clean(s: string): string {
  return Array.from(s.normalize('NFC'))
    .filter((ch) => (ch >= ' ' && ch <= '~') || ch in EXTRA)
    .join('');
}

function charWidth(ch: string, bold: boolean): number {
  const code = ch.charCodeAt(0);
  if (code >= 32 && code <= 126) return ((bold ? BOLD : REGULAR)[code - 32] ?? 556) / 1000;
  return (EXTRA[ch]?.w ?? 556) / 1000;
}

export const textWidth = (s: string, size: number, bold = false) =>
  Array.from(s).reduce((sum, ch) => sum + charWidth(ch, bold) * size, 0);

/** A PDF string literal, with WinAnsi characters written as octal escapes. */
function pdfString(s: string): string {
  let out = '';
  for (const ch of Array.from(s)) {
    if (ch === '\\' || ch === '(' || ch === ')') out += `\\${ch}`;
    else if (ch >= ' ' && ch <= '~') out += ch;
    else {
      const code = EXTRA[ch]?.code;
      if (code !== undefined) out += `\\${code.toString(8)}`;
    }
  }
  return `(${out})`;
}

/** Breaks text into lines no wider than `width`; `first` is the room on the first line. */
function wrap(text: string, size: number, width: number, bold = false, first = width): string[] {
  const words = clean(text).split(/\s+/).filter(Boolean);
  const lines: string[] = [];
  let line = '';
  for (const word of words) {
    const next = line ? `${line} ${word}` : word;
    const room = lines.length === 0 ? first : width;
    if (line && textWidth(next, size, bold) > room) {
      lines.push(line);
      line = word;
    } else line = next;
  }
  if (line) lines.push(line);
  return lines;
}

interface Page {
  ops: string[];
}

interface Run {
  text: string;
  bold?: boolean;
  blue?: boolean;
}

export function renderCvPdf(req: CvRenderRequest): string {
  let current: Page = { ops: [] };
  const pages: Page[] = [current];
  let y = PAGE_H - TOP;
  const page = () => current;
  /** Starts a new page when the next `h` points would run into the footer. */
  const need = (h: number) => {
    if (y - h < BOTTOM) {
      current = { ops: [] };
      pages.push(current);
      y = PAGE_H - TOP;
    }
  };
  const draw = (run: Run, x: number, size: number) => {
    const colour = run.blue ? '0.07 0.33 0.75 rg' : '0 0 0 rg';
    page().ops.push(
      `${colour} BT /${run.bold ? 'F2' : 'F1'} ${String(size)} Tf ${x.toFixed(2)} ${y.toFixed(2)} Td ${pdfString(run.text)} Tj ET`,
    );
    return x + textWidth(run.text, size, run.bold);
  };
  const runsWidth = (runs: Run[], size: number) =>
    runs.reduce((sum, r) => sum + textWidth(r.text, size, r.bold), 0);

  // Header: the name, centred and upper-case, then one centred contact line.
  const name = clean(req.name || 'Sample Candidate').toUpperCase();
  y -= 15;
  draw({ text: name, bold: true }, (PAGE_W - textWidth(name, 18, true)) / 2, 18);
  y -= 13;
  const contacts: Run[] = [];
  req.contacts.forEach((c, i) => {
    if (i > 0) contacts.push({ text: '  |  ' });
    contacts.push({ text: clean(c.text), blue: Boolean(c.url) });
  });
  let x = (PAGE_W - runsWidth(contacts, 8.6)) / 2;
  for (const r of contacts) x = draw(r, x, 8.6);
  if (req.headline) {
    y -= 11.5;
    const h = clean(req.headline);
    draw({ text: h }, (PAGE_W - textWidth(h, BODY)) / 2, BODY);
  }
  y -= 6;

  /** Wrapped text from `x0` after any bold lead-in, later lines indented to `indent`. */
  const paragraph = (lead: Run[], rest: string, x0: number, indent = x0) => {
    const leadW = runsWidth(lead, BODY);
    const lines = wrap(rest, BODY, RIGHT - indent, false, RIGHT - x0 - leadW);
    need(LINE);
    y -= LINE;
    let cx = x0;
    for (const r of lead) cx = draw(r, cx, BODY);
    lines.forEach((l, i) => {
      if (i > 0) {
        need(LINE);
        y -= LINE;
      }
      draw({ text: l }, i === 0 ? cx : indent, BODY);
    });
  };

  for (const section of req.sections) {
    need(40);
    y -= 16.5;
    draw({ text: clean(section.title).toUpperCase(), bold: true }, LEFT, 10.6);
    y -= 3.4;
    page().ops.push(`0 0 0 RG 0.6 w ${String(LEFT)} ${y.toFixed(2)} m ${String(RIGHT)} ${y.toFixed(2)} l S`);
    y -= 2.2;
    if (section.kind === 'lines') {
      for (const l of section.lines) {
        if (l.includes('\t')) {
          // Tab-separated items sit in a row with room between them, like a languages line.
          need(LINE);
          y -= LINE;
          let cx = LEFT;
          for (const item of l.split('\t')) cx = draw({ text: clean(item) }, cx, BODY) + 28;
        } else paragraph([], l, LEFT);
      }
    } else if (section.kind === 'skills') {
      for (const row of section.rows) {
        const at = row.indexOf(': ');
        if (at > 0) {
          const label = `${clean(row.slice(0, at))}: `;
          paragraph([{ text: label, bold: true }], row.slice(at + 2), LEFT, LEFT + 30);
        } else paragraph([], row, LEFT);
      }
    } else {
      section.entries.forEach((entry, n) => {
        need(LINE * 2.5);
        if (n > 0) y -= 3;
        const title = clean(entry.title);
        const dates = entry.dates ? clean(entry.dates) : '';
        const room = TEXT_W - (dates ? textWidth(dates, BODY) + 10 : 0);
        wrap(title, BODY, room, true).forEach((l, i) => {
          y -= LINE;
          draw({ text: l, bold: true }, LEFT, BODY);
          if (i === 0 && dates) draw({ text: dates }, RIGHT - textWidth(dates, BODY), BODY);
        });
        if (entry.subtitle) paragraph([], entry.subtitle, LEFT);
        const markX = LEFT + 4;
        const textX = markX + textWidth('\u2013', BODY) + 5;
        for (const b of entry.bullets) {
          wrap(b, BODY, RIGHT - textX).forEach((l, i) => {
            need(LINE);
            y -= LINE;
            if (i === 0) draw({ text: '\u2013' }, markX, BODY);
            draw({ text: l }, textX, BODY);
          });
        }
      });
    }
  }

  // Footer on every page: this is sample data.
  for (const p of pages) {
    const w = textWidth(FOOTER, 7);
    p.ops.push(
      `0.55 0.55 0.58 rg BT /F1 7 Tf ${((PAGE_W - w) / 2).toFixed(2)} 20 Td ${pdfString(FOOTER)} Tj ET`,
    );
  }
  return assemble(pages);
}

/** Writes the PDF objects with a correct cross-reference table, so every viewer opens it. */
function assemble(pages: Page[]): string {
  const objects: string[] = [];
  const fontObj = (base: string) => `<</Type/Font/Subtype/Type1/BaseFont/${base}/Encoding/WinAnsiEncoding>>`;
  // 1 catalog, 2 pages, 3 regular font, 4 bold font, then a page and its contents for each page.
  const kids = pages.map((_, i) => `${String(5 + i * 2)} 0 R`).join(' ');
  objects.push('<</Type/Catalog/Pages 2 0 R>>');
  objects.push(`<</Type/Pages/Kids[${kids}]/Count ${String(pages.length)}>>`);
  objects.push(fontObj('Helvetica'));
  objects.push(fontObj('Helvetica-Bold'));
  pages.forEach((p, i) => {
    const content = p.ops.join('\n');
    objects.push(
      `<</Type/Page/Parent 2 0 R/MediaBox[0 0 ${String(PAGE_W)} ${String(PAGE_H)}]/Contents ${String(6 + i * 2)} 0 R/Resources<</Font<</F1 3 0 R/F2 4 0 R>>>>>>`,
    );
    objects.push(`<</Length ${String(content.length)}>>\nstream\n${content}\nendstream`);
  });
  let out = '%PDF-1.4\n';
  const offsets: number[] = [];
  objects.forEach((body, i) => {
    offsets.push(out.length);
    out += `${String(i + 1)} 0 obj\n${body}\nendobj\n`;
  });
  const xref = out.length;
  out += `xref\n0 ${String(objects.length + 1)}\n0000000000 65535 f \n`;
  for (const o of offsets) out += `${String(o).padStart(10, '0')} 00000 n \n`;
  out += `trailer\n<</Size ${String(objects.length + 1)}/Root 1 0 R>>\nstartxref\n${String(xref)}\n%%EOF\n`;
  return out;
}
