import { describe, expect, it } from 'vitest';
import { yearsAsked } from './yearsAsked';

describe('yearsAsked', () => {
  it.each([
    ['• 1–3 years of experience in accounting', '1–3 years'],
    ['0 to 2 years of relevant experience', '0–2 years'],
    ['Minimum 1 year of experience in sales', '1 year'],
    ['At least two (2) years of experience', '2 years'],
    ['3+ years of professional experience, 1+ years of AI', '3+ years'],
    ['Five years\u2019 experience in audit', '5 years'],
    ['1 year to 3 years of experience', '1–3 years'],
  ])('reads "%s"', (text, years) => {
    expect(yearsAsked(text)).toBe(years);
  });

  it.each(['Our 55-year heritage', 'a 1-year contract', 'Founded 10 years ago', '', null])(
    'finds none in "%s"',
    (text) => {
      expect(yearsAsked(text)).toBeNull();
    },
  );
});
