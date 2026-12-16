import { describe, expect, it } from 'vitest';
import { toLines, type TextItem } from './pdfText';

const run = (str: string, x: number, y: number, width = str.length * 5): TextItem => ({
  str,
  transform: [10, 0, 0, 10, x, y],
  width,
  height: 10,
});

describe('toLines', () => {
  it('orders lines top to bottom and runs left to right', () => {
    expect(toLines([run('second', 50, 680), run('first', 50, 700)])).toEqual(['first', 'second']);
  });

  it('keeps a right-aligned date apart with a tab', () => {
    expect(toLines([run('Jun 2026 – Present', 480, 600), run('Intern', 50, 600.5)])).toEqual([
      'Intern\tJun 2026 – Present',
    ]);
  });

  it('joins runs of one sentence with a space', () => {
    expect(toLines([run('Built', 50, 500, 25), run('a service', 77, 500)])).toEqual(['Built a service']);
  });
});
