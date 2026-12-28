import { describe, expect, it } from 'vitest';
import type { MatchSummary } from '@/api/matching';
import { hasWord, hiddenWords, languageIn, withoutWord, withWord } from './hiddenCompanies';

const titled = (title: string) => ({ title }) as MatchSummary;

describe('words that hide a job', () => {
  it('are kept apart from hidden companies, once each', () => {
    const kept = ['senior', 'company:Acme'];
    expect(hiddenWords(kept)).toEqual(['senior']);
    expect(withWord(kept, ' Senior ')).toEqual(['company:Acme', 'senior']);
    expect(withoutWord(kept, 'SENIOR')).toEqual(['company:Acme']);
    expect(withoutWord(kept, 'company:acme')).toEqual(kept);
  });

  it('match whole words of the title only', () => {
    expect(hasWord('German')(titled('Accountant (German speaker)'))).toBe(true);
    expect(hasWord('lead')(titled('Leadership Trainee'))).toBe(false);
    expect(hasWord('c++')(titled('Junior C++ Developer'))).toBe(true);
  });
});

describe('the language a title names', () => {
  it.each([
    ['Accountant (German speaker)', 'German'],
    ['Customer Support, FRENCH', 'French'],
    ['Lab Assistant, German University in Cairo', null],
    ['Junior Accountant', null],
  ])('%s: %s', (title, language) => {
    expect(languageIn(title)).toBe(language);
  });
});
