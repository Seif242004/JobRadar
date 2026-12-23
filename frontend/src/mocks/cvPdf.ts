import type { CvRenderRequest } from '@/api/tailoring';

/**
 * Draws a CV as a real one-page PDF in the browser, for the demo, which has no server to do it.
 * Plain Helvetica and A4, laid out like the server's CVs: name, headline and contacts, then each
 * section with a rule under its title. A footer marks it as a sample. Everything stays ASCII, so the
 * file can be built as a string; the WinAnsi encoding gives the bullet and dashes.
 */

const PAGE_W = 595;
const PAGE_H = 842;
const MARGIN = 50;
const TEXT_W = PAGE_W - 2 * MARGIN;
const FOOTER = 'Made in the JobRadar demo with sample data.';

/** Approximate Helvetica advance widths (per 1000 em) for the characters a CV uses. */
const NARROW = new Set([
  'i',
  'j',
  'l',
  '.',
  ',',
  ':',
  ';',
  "'",
  '!',
  '|',
  ' ',
  'I',
  'f',
  't',
  'r',
  '(',
  ')',
  '/',
]);
const WIDE = new Set(['m', 'w', 'M', 'W', '@', '%']);
function charWidth(ch: string, bold: boolean): number {
  let w = NARROW.has(ch) ? 0.29 : WIDE.has(ch) ? 0.86 : /[A-Z0-9]/.test(ch) ? 0.68 : 0.56;
  if (bold) w *= 1.06;
  return w;
}
const textWidth = (s: string, size: number, bold = false) =>
  Array.from(s).reduce((sum, ch) => sum + charWidth(ch, bold) * size, 0);

/** Keeps the text to what Helvetica's WinAnsi encoding can show. */
function ascii(s: string): string {
  return s
    .replace(/[\u2018\u2019]/g, "'")
    .replace(/[\u201C\u201D]/g, '"')
    .replace(/[\u2013\u2014]/g, '-')
    .replace(/\u2026/g, '...')
    .replace(/\u00B7/g, '|')
    .replace(/[^\x20-\x7E]/g, '');
}

const escape = (s: string) => s.replace(/\\/g, '\\\\').replace(/\(/g, '\\(').replace(/\)/g, '\\)');

function wrap(text: string, size: number, width: number, bold = false): string[] {
  const words = ascii(text).split(/\s+/).filter(Boolean);
  const lines: string[] = [];
  let line = '';
  for (const w of words) {
    const next = line ? `${line} ${w}` : w;
    if (line && textWidth(next, size, bold) > width) {
      lines.push(line);
      line = w;
    } else line = next;
  }
  if (line) lines.push(line);
  return lines;
}

interface Page {
  ops: string[];
}

export function renderCvPdf(req: CvRenderRequest): string {
  const pages: Page[] = [{ ops: [] }];
  let y = PAGE_H - MARGIN;
  const page = () => pages[pages.length - 1]!;
  const need = (h: number) => {
    if (y - h < MARGIN + 24) {
      pages.push({ ops: [] });
      y = PAGE_H - MARGIN;
    }
  };
  const text = (s: string, x: number, size: number, opts: { bold?: boolean; grey?: boolean } = {}) => {
    const colour = opts.grey ? '0.35 0.35 0.38 rg' : '0.08 0.08 0.1 rg';
    page().ops.push(
      `${colour} BT /${opts.bold ? 'F2' : 'F1'} ${size} Tf ${x.toFixed(1)} ${y.toFixed(1)} Td (${escape(s)}) Tj ET`,
    );
  };
  const rule = () =>
    page().ops.push(
      `0.75 0.75 0.78 RG 0.6 w ${MARGIN} ${y.toFixed(1)} m ${PAGE_W - MARGIN} ${y.toFixed(1)} l S`,
    );

  // Header.
  text(ascii(req.name || 'Sample Candidate'), MARGIN, 20, { bold: true });
  y -= 18;
  if (req.headline) {
    text(ascii(req.headline), MARGIN, 10.5, { grey: true });
    y -= 14;
  }
  const contacts = req.contacts.map((c) => ascii(c.text)).filter(Boolean);
  for (const line of wrap(contacts.join('  |  '), 9, TEXT_W)) {
    text(line, MARGIN, 9, { grey: true });
    y -= 12;
  }
  y -= 6;

  for (const section of req.sections) {
    need(40);
    y -= 6;
    text(ascii(section.title).toUpperCase(), MARGIN, 10.5, { bold: true });
    y -= 5;
    rule();
    y -= 13;
    if (section.kind === 'lines') {
      for (const l of section.lines) {
        for (const w of wrap(l, 9.5, TEXT_W)) {
          need(12);
          text(w, MARGIN, 9.5);
          y -= 12;
        }
      }
    } else if (section.kind === 'skills') {
      for (const row of section.rows) {
        for (const w of wrap(row, 9.5, TEXT_W)) {
          need(12);
          text(w, MARGIN, 9.5);
          y -= 12;
        }
      }
    } else {
      for (const entry of section.entries) {
        need(28);
        const title = ascii(entry.title);
        if (title) {
          text(title, MARGIN, 10, { bold: true });
          if (entry.dates) {
            const d = ascii(entry.dates);
            text(d, PAGE_W - MARGIN - textWidth(d, 9), 9, { grey: true });
          }
          y -= 12;
        }
        if (entry.subtitle) {
          text(ascii(entry.subtitle), MARGIN, 9, { grey: true });
          y -= 12;
        }
        for (const b of entry.bullets) {
          const lines = wrap(b, 9.5, TEXT_W - 12);
          lines.forEach((l, i) => {
            need(12);
            if (i === 0)
              page().ops.push(
                `0.08 0.08 0.1 rg BT /F1 9.5 Tf ${MARGIN + 2} ${y.toFixed(1)} Td (\\225) Tj ET`,
              );
            text(l, MARGIN + 12, 9.5);
            y -= 12;
          });
        }
        y -= 4;
      }
    }
    y -= 4;
  }

  // Footer on every page: this is sample data.
  for (const p of pages) {
    const w = textWidth(FOOTER, 7.5);
    p.ops.push(
      `0.55 0.55 0.58 rg BT /F1 7.5 Tf ${((PAGE_W - w) / 2).toFixed(1)} 28 Td (${escape(FOOTER)}) Tj ET`,
    );
  }
  return assemble(pages);
}

/** Writes the PDF objects with a correct cross-reference table, so every viewer opens it. */
function assemble(pages: Page[]): string {
  const objects: string[] = [];
  const fontObj = (base: string) => `<</Type/Font/Subtype/Type1/BaseFont/${base}/Encoding/WinAnsiEncoding>>`;
  // 1 catalog, 2 pages, 3 regular font, 4 bold font, then a page and its contents for each page.
  const kids = pages.map((_, i) => `${5 + i * 2} 0 R`).join(' ');
  objects.push('<</Type/Catalog/Pages 2 0 R>>');
  objects.push(`<</Type/Pages/Kids[${kids}]/Count ${pages.length}>>`);
  objects.push(fontObj('Helvetica'));
  objects.push(fontObj('Helvetica-Bold'));
  pages.forEach((p, i) => {
    const content = p.ops.join('\n');
    objects.push(
      `<</Type/Page/Parent 2 0 R/MediaBox[0 0 ${PAGE_W} ${PAGE_H}]/Contents ${6 + i * 2} 0 R/Resources<</Font<</F1 3 0 R/F2 4 0 R>>>>>>`,
    );
    objects.push(`<</Length ${content.length}>>\nstream\n${content}\nendstream`);
  });
  let out = '%PDF-1.4\n';
  const offsets: number[] = [];
  objects.forEach((body, i) => {
    offsets.push(out.length);
    out += `${i + 1} 0 obj\n${body}\nendobj\n`;
  });
  const xref = out.length;
  out += `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n`;
  for (const o of offsets) out += `${String(o).padStart(10, '0')} 00000 n \n`;
  out += `trailer\n<</Size ${objects.length + 1}/Root 1 0 R>>\nstartxref\n${xref}\n%%EOF\n`;
  return out;
}
