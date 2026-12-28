import { describe, expect, it } from 'vitest';
import { languagesAsked, licenceAsked, militaryAsked, shiftsAsked } from './asks';

describe('what a posting asks for besides skills', () => {
  it.each([
    ['Fluent in German and English', ['German']],
    ['German (C1) is a must', ['German C1']],
    ['C1 German speaker for our support desk', ['German C1']],
    ['Very good command of written and spoken French', ['French']],
    ['French is a plus. Fluency in Italian is required.', ['Italian']],
    ['Knowledge of Turkish is a plus', ['Turkish (a plus)']],
    ['Excellent English, French or Spanish language skills', ['French', 'Spanish']],
  ])('%s', (text, languages) => {
    expect(languagesAsked(text)).toEqual(languages);
  });

  it.each([
    'Our German parent company builds pumps',
    'Good knowledge of the French market',
    'Fluent English and Arabic',
    'Experience with French customers',
    '',
    null,
  ])('finds no language in "%s"', (text) => {
    expect(languagesAsked(text)).toEqual([]);
  });

  it('finds shifts, but not in a promise that there are none', () => {
    expect(shiftsAsked('Ability to work rotational shifts')).toBe('rotating');
    expect(shiftsAsked('Working hours: 24/7 shifts')).toBe('rotating');
    expect(shiftsAsked('Flexibility for night shifts')).toBe('night');
    expect(shiftsAsked('No night shifts')).toBeNull();
    expect(shiftsAsked('A shift in how we think')).toBeNull();
  });

  it('finds military service and a driving licence', () => {
    expect(militaryAsked('Males must have completed or be exempted from military service')).toBe(true);
    expect(militaryAsked('We build software for the military')).toBe(false);
    expect(licenceAsked('Valid driving license')).toBe(true);
    expect(licenceAsked('Owns a car')).toBe(true);
    expect(licenceAsked('Software license management')).toBe(false);
  });
});
