import { describe, expect, it } from 'vitest';
import { attachLinks, toLines, type TextItem } from './pdfText';

const run = (str: string, x: number, y: number, width = str.length * 5): TextItem => ({
  str,
  transform: [10, 0, 0, 10, x, y],
  width,
  height: 10,
});

const text = (items: TextItem[]) => toLines(items).map((l) => l.text);

describe('toLines', () => {
  it('orders lines top to bottom and runs left to right', () => {
    expect(text([run('second', 50, 680), run('first', 50, 700)])).toEqual(['first', 'second']);
  });

  it('keeps a right-aligned date apart with a tab', () => {
    expect(text([run('Jun 2026 – Present', 480, 600), run('Intern', 50, 600.5)])).toEqual([
      'Intern\tJun 2026 – Present',
    ]);
  });

  it('joins runs of one sentence with a space', () => {
    expect(text([run('Built', 50, 500, 25), run('a service', 77, 500)])).toEqual(['Built a service']);
  });

  it('treats a whitespace run as a gap, so a right-aligned place still gets its tab', () => {
    const space = { ...run(' ', 120, 600), width: 300 };
    expect(text([run('Acme', 50, 600, 70), space, run('Cairo, Egypt', 420, 600)])).toEqual([
      'Acme\tCairo, Egypt',
    ]);
  });

  it('reads a word written with a space after every letter as the word it is', () => {
    expect(text([run('S K I L L S', 50, 500)])).toEqual(['SKILLS']);
    const letters = Array.from('NADINESHERIF', (c, i) => run(c, 50 + i * 12 + (i > 5 ? 12 : 0), 700, 7));
    expect(text(letters)).toEqual(['NADINE SHERIF']);
  });
});

describe('attachLinks', () => {
  it('finds which words of a joined run a link covers', () => {
    // "GitHub" sits at the end of one run; the link box covers only that word.
    const line = run('+20 100 200 3000 | GitHub', 100, 700, 130);
    const items = attachLinks([line], [{ url: 'https://github.com/me', rect: [197, 697, 230, 709] }]);
    const [l] = toLines(items);
    expect(l?.text).toBe('+20 100 200 3000 | GitHub');
    expect(l?.links).toEqual([{ text: 'GitHub', url: 'https://github.com/me' }]);
  });

  it('marks a run that the box covers whole', () => {
    const items = attachLinks(
      [run('Pathfinder', 40, 500)],
      [{ url: 'https://x.dev/p', rect: [40, 497, 90, 509] }],
    );
    expect(items[0]?.url).toBe('https://x.dev/p');
  });
});
