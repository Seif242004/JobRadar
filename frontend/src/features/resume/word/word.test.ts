import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import type { Flow } from '../page/model';
import { lineText } from '../page/model';
import { readPages } from '../page/readPage';
import { parseResumeText } from '../parse';
import { readDoc } from '../pdfText';
import { asPdf } from './asPdf';
import { markFor } from './wordBlocks';
import { wordToPdf } from './wordToPdf';

const here = `${process.cwd()}/src/features/resume`;
const bytesOf = (name: string) => new Uint8Array(readFileSync(`${here}/__fixtures__/${name}`)).buffer;
const font = (url: string) =>
  Promise.resolve(new Uint8Array(readFileSync(process.cwd() + url.replace(/\?.*/, ''))));

async function open(data: ArrayBuffer | Uint8Array) {
  const pdfjs = await import('pdfjs-dist/legacy/build/pdf.mjs');
  const doc = await pdfjs.getDocument({
    data: new Uint8Array(data).slice(),
    fontExtraProperties: true,
    verbosity: 0,
  }).promise;
  return {
    flow: (await readPages(doc, pdfjs.OPS)).flow,
    resume: parseResumeText(await readDoc(doc)),
    pages: doc.numPages,
  };
}

/** Every word with its place on the page. */
const placesOf = (flow: Flow) => {
  let y = 0;
  return flow.lines.flatMap((l) => {
    y += l.gap;
    return l.atoms.map((a) => ({ text: a.text, x: a.x, y }));
  });
};

describe('a Word CV', () => {
  it('is laid out like the PDF made from the same file: same lines, each word within a point', async () => {
    const mine = await open(await wordToPdf(bytesOf('word-one-page.docx'), 'CV', font));
    const theirs = await open(bytesOf('word-one-page.pdf'));
    expect(mine.pages).toBe(1);
    expect(mine.flow.lines.map((l) => lineText(l.atoms))).toEqual(
      theirs.flow.lines.map((l) => lineText(l.atoms)),
    );
    const a = placesOf(mine.flow);
    const b = placesOf(theirs.flow);
    const off = a.map((w, i) => Math.max(Math.abs(w.x - (b[i]?.x ?? 0)), Math.abs(w.y - (b[i]?.y ?? 0))));
    expect(Math.max(...off)).toBeLessThan(1);
    expect(mine.resume.links).toEqual(theirs.resume.links);
  });

  it('reads tables, list styles, theme fonts and a header with the contact details', async () => {
    const { resume, flow } = await open(await wordToPdf(bytesOf('word-table.docx'), 'CV', font));
    expect(resume.name).toBe('Hana Fawzy');
    expect(resume.email).toBe('hana.fawzy@example.com');
    expect(resume.experience.map((e) => [e.role, e.company, e.start, e.bullets.length])).toEqual([
      ['Accounting Trainee', 'Lotus Paper Mills', 'Jul 2026', 2],
      ['Audit Intern', 'Nile & Partners', 'Jun 2025', 1],
    ]);
    expect(resume.skills.map((s) => s.items).join()).not.toMatch(/\d\./);
    expect(flow.lines.some((l) => lineText(l.atoms).startsWith('3. Arabic'))).toBe(true);
  });

  it('draws the marks of picture fonts as real ones', () => {
    expect(markFor('\uF0B7', 'Symbol')).toBe('•');
    expect(markFor('§', 'Wingdings')).toBe('▪');
    expect(markFor('o', 'Courier New')).toBe('◦');
    expect(markFor('o', 'Calibri')).toBe('o');
  });
});

/** jsdom's files cannot be read, unlike a browser's. */
const fileOf = (bytes: ArrayBuffer, name: string) =>
  Object.assign(new File([], name), { arrayBuffer: () => Promise.resolve(bytes) });

describe('the chosen file', () => {
  it('is left as it is when it is a PDF, whatever its name', async () => {
    const pdf = fileOf(bytesOf('word-one-page.pdf'), 'cv.docx');
    expect(await asPdf(pdf)).toBe(pdf);
  });
  it('says what to do with an old Word file or a zip that is no CV', async () => {
    const old = fileOf(new Uint8Array([0xd0, 0xcf, 0x11, 0xe0, 1]).buffer, 'cv.doc');
    await expect(asPdf(old)).rejects.toThrow(/old Word file/);
    const zip = fileOf(new Uint8Array([0x50, 0x4b, 3, 4, 0, 0]).buffer, 'cv.docx');
    await expect(asPdf(zip)).rejects.toThrow(/could not be read/);
  });
});
