import { describe, expect, it } from 'vitest';
import { renderCvPdf } from './cvPdf';

/** Reads the byte offsets listed in the xref table. */
function xrefOffsets(pdf: string): number[] {
  const start = Number(/startxref\n(\d+)/.exec(pdf)?.[1]);
  const lines = pdf.slice(start).split('\n');
  const count = Number(lines[1]?.split(' ')[1]);
  return lines.slice(3, 2 + count).map((l) => Number(l.slice(0, 10)));
}

const LONG = Array.from({ length: 40 }, (_, i) => `word${String(i)}`).join(' ');

describe('renderCvPdf', () => {
  const pdf = renderCvPdf({
    name: 'Sample Person',
    headline: 'Backend student',
    contacts: [{ text: 'sample@example.com' }],
    sections: [
      {
        kind: 'entries',
        title: 'Experience',
        entries: [
          {
            title: 'Backend intern',
            subtitle: 'Sample company',
            dates: '2025',
            bullets: [LONG],
          },
        ],
      },
      { kind: 'skills', title: 'Skills', rows: ['Languages: Java, Python'] },
    ],
  });

  it('writes a PDF whose xref points at every object', () => {
    expect(pdf.startsWith('%PDF-1.4')).toBe(true);
    expect(pdf.trimEnd().endsWith('%%EOF')).toBe(true);
    for (const [i, offset] of xrefOffsets(pdf).entries()) {
      expect(pdf.slice(offset, offset + 12)).toMatch(new RegExp(`^${String(i + 1)} 0 obj`));
    }
  });

  it('draws the name, the sections and the sample footer', () => {
    expect(pdf).toContain('(SAMPLE PERSON)');
    expect(pdf).toContain('(EXPERIENCE)');
    expect(pdf).toMatch(/\/F2 [\d.]+ Tf [\d.]+ [\d.]+ Td \(Languages: \) Tj/);
    expect(pdf).toContain('(Java, Python)');
    expect(pdf).toContain('(Sample CV made in the JobRadar demo.');
  });

  it('writes dashes and middle dots in the PDF encoding', () => {
    const out = renderCvPdf({
      name: 'A',
      contacts: [],
      sections: [
        {
          kind: 'entries',
          title: 'Experience',
          entries: [
            { title: 'Intern \u00b7 Sample Co', dates: 'Jan 2025 \u2013 Present', bullets: ['Did a thing.'] },
          ],
        },
      ],
    });
    expect(out).toContain('(Intern \\267 Sample Co)');
    expect(out).toContain('(Jan 2025 \\226 Present)');
    expect(out).toContain('(\\226)');
  });

  it('wraps a long bullet onto more than one line', () => {
    const shown = [...pdf.matchAll(/\(([^)]*word\d[^)]*)\) Tj/g)].map((m) => m[1]);
    expect(shown.length).toBeGreaterThan(1);
    expect(shown.join(' ').replace(/\s+/g, ' ').trim()).toBe(LONG);
  });
});
