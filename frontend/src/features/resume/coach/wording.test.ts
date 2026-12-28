import { describe, expect, it } from 'vitest';
import {
  pastOf,
  spell,
  spellSkills,
  splitLine,
  tighten,
  verbFirst,
  withoutCliches,
  withoutOdd,
  withoutSoft,
} from './wording';

const reworded = (s: string) => verbFirst(tighten(spell(withoutOdd(s))))?.text ?? null;

describe('opening a line with its verb', () => {
  it.each([
    [
      'Responsible for developing and maintaining the company website',
      'Developed and maintained the company website',
    ],
    [
      'I was responsible for recieving invoices and entering it on the system',
      'Received invoices and entered it on the system',
    ],
    ['Maintenance of pumps', 'Maintained pumps'],
    ['Selling products and handling cash', 'Sold products and handled cash'],
    ['My role was to design the database', 'Designed the database'],
    ['Helping the accountant with the closing', 'Supported the accountant with the closing'],
    ['Successfully managed a team of 5', 'Managed a team of 5'],
    [
      'Solely wrote a library catalogue: a Go service and a Vue page',
      'Wrote a library catalogue alone: a Go service and a Vue page',
    ],
    ['Data entry of 40 forms', 'Entered data of 40 forms'],
  ])('%s', (before, after) => {
    expect(reworded(before)).toBe(after);
    // Putting it right once is enough.
    expect(reworded(after)).toBe(after);
  });

  it('leaves the choice to the person when it cannot know what was done', () => {
    expect(verbFirst('Assisted in preparing VAT returns')).toEqual({
      text: 'Contributed to preparing VAT returns',
      sure: false,
    });
    expect(verbFirst('Web app that shows the nearest stop')).toBeNull();
  });

  it('knows the past of regular and irregular verbs, and no more than verbs', () => {
    expect(['writing', 'manage', 'plans', 'applying', 'led'].map(pastOf)).toEqual([
      'wrote',
      'managed',
      'planned',
      'applied',
      'led',
    ]);
    expect(pastOf('invoice')).toBe('invoiced');
    expect(pastOf('website')).toBeNull();
  });
});

describe('spelling and names', () => {
  it('fixes slips and writes tools their own way', () => {
    expect(spell('Bachlor project with nodejs , mysql and github')).toBe(
      'Bachelor project with Node.js, MySQL and GitHub',
    );
    expect(spell('EXPERIANCE')).toBe('EXPERIENCE');
    expect(spellSkills('excel, sap, power bi')).toBe('Excel, SAP, Power BI');
    expect(spellSkills('excel (pivot tables, lookups), odoo')).toBe('Excel (pivot tables, lookups), Odoo');
  });

  it('leaves addresses, everyday words and correct text alone', () => {
    for (const s of [
      'See github.com/layla/java-app and layla@javascript.example.com',
      'Travelled to Java and back',
      'Used C++, .NET and CI/CD; p95 went from 1.8 s to 220 ms',
      'Raised EGP 40,000 from 5 sponsors',
    ])
      expect(spell(s)).toBe(s);
  });
});

describe('words that say nothing', () => {
  it('drops filler and keeps the facts', () => {
    expect(tighten('Utilized Excel in order to make various reports etc.')).toBe(
      'Used Excel to make several reports',
    );
    expect(tighten('Paid suppliers and any other tasks from my manager')).toBe('Paid suppliers');
    expect(withoutCliches('Motivated and hard-working finance student with two audit internships.')).toBe(
      'Finance student with two audit internships.',
    );
    // What is left would not be a sentence, so the person decides.
    expect(withoutCliches('I am a hard working person.')).toBeNull();
    expect(withoutSoft('Excel, team player, SAP, fast learner')).toBe('Excel, SAP');
    expect(withoutSoft('Excel, Leadership')).toBeNull();
  });

  it('turns symbols into words or nothing', () => {
    expect(withoutOdd('🚀 Cut load time 4 s → 1 s ★')).toBe('Cut load time 4 s to 1 s');
  });
});

describe('splitting a long line', () => {
  it('gives two lines that both start with a verb and lose no word that matters', () => {
    const parts = splitLine(
      'Moved 48,000 patient letters from shared folders into an archive the front desk can search, checking every night that new letters arrived and writing the alert that caught three failed imports in the first month of use',
    );
    expect(parts).toEqual([
      'Moved 48,000 patient letters from shared folders into an archive the front desk can search',
      'Checked every night that new letters arrived and wrote the alert that caught three failed imports in the first month of use',
    ]);
  });
  it('does not cut a line that has no place to cut', () => {
    expect(splitLine('A long list of nouns '.repeat(12))).toBeNull();
  });
});
