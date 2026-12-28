import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { resumeToText } from '../model';
import { parseResumeText } from '../parse';
import { readDoc } from '../pdfText';
import { sampleResume } from '../samples';
import { wordOf } from './writeWord';
import { wordToPdf } from './wordToPdf';
import { openZip } from './zip';
import { crc32 } from './zipFiles';

const font = (url: string) =>
  Promise.resolve(new Uint8Array(readFileSync(process.cwd() + url.replace(/\?.*/, ''))));

describe('a CV as a Word file', () => {
  it('counts check sums the way zip readers do', () => {
    expect(crc32(new TextEncoder().encode('123456789'))).toBe(0xcbf43926);
  });

  it('reads back as the same CV, word for word', async () => {
    const cv = sampleResume();
    const pdf = await wordToPdf(wordOf(cv).buffer, 'cv', font);
    const pdfjs = await import('pdfjs-dist/legacy/build/pdf.mjs');
    const doc = await pdfjs.getDocument({ data: pdf.slice(), fontExtraProperties: true, verbosity: 0 })
      .promise;
    expect(doc.numPages).toBe(1);
    const back = parseResumeText(await readDoc(doc));
    const words = (s: string) => s.replace(/[|,]/g, ' ').split(/\s+/).filter(Boolean).sort();
    expect(words(resumeToText(back))).toEqual(words(resumeToText(cv)));
    expect(back.experience.map((e) => e.bullets)).toEqual(cv.experience.map((e) => e.bullets));
  });

  it('keeps signs that XML uses, and leaves out what Word refuses', async () => {
    const cv = { ...sampleResume(), summary: 'R&D <intern> "A"\u0007' };
    const xml = await openZip(wordOf(cv).buffer)('word/document.xml');
    expect(xml).toContain('R&amp;D &lt;intern&gt; &quot;A&quot;</w:t>');
    expect(
      new DOMParser().parseFromString(xml ?? '', 'application/xml').querySelector('parsererror'),
    ).toBeNull();
  });

  it('sets a cover letter under the same name, and nothing of the CV itself', async () => {
    const cv = sampleResume();
    const xml =
      (await openZip(wordOf(cv, 'Dear team,\n\nI want to join.\n\nNour').buffer)('word/document.xml')) ?? '';
    const said = [...xml.matchAll(/<w:t[^>]*>([^<]*)/g)].map((m) => m[1]);
    expect(said[0]).toBe(cv.name);
    expect(said.slice(-3)).toEqual(['Dear team,', 'I want to join.', 'Nour']);
    expect(xml).not.toContain(cv.experience[0]?.bullets[0]);
  });
});
