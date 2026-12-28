import { describe, expect, it } from 'vitest';
import type { Resume } from '../model';
import { sampleResume } from '../samples';
import { apply, applySafe, review, type Finding } from './review';
import { mailMeant, wrongMobile } from './slips';

const find = (r: Resume, title: RegExp): Finding => {
  const f = review(r).findings.find((x) => x.reasons.some((y) => title.test(y.title)));
  if (!f) throw new Error(`no finding ${String(title)}`);
  return f;
};

describe('slips', () => {
  it('knows an address with a letter out of place, and leaves a good one alone', () => {
    expect(mailMeant('mona@gmial.com')).toBe('mona@gmail.com');
    expect(mailMeant('mona@gmail.con')).toBe('mona@gmail.com');
    expect(mailMeant('mona@hotmial.com')).toBe('mona@hotmail.com');
    for (const good of ['mona@gmail.com', 'mona@yahoo.co.uk', 'mona@gmx.de', 'mona@ymail.com', ''])
      expect(mailMeant(good), good).toBeNull();
    const r = { ...sampleResume(), email: 'mona@gmial.com' };
    const f = find(r, /mistyped/);
    // The person looks at it first: only they know their address.
    expect(applySafe(r).resume.email).toBe('mona@gmial.com');
    expect(apply(r, f).email).toBe('mona@gmail.com');
  });

  it('knows an Egyptian mobile number that cannot be right, and says nothing about other countries', () => {
    for (const bad of ['0100555014', '+20 100 555 01', '01305550142', '010055501422'])
      expect(wrongMobile(bad), bad).toBe(true);
    for (const good of [
      '01005550142',
      '+20 100 555 0142',
      '(+20) 1005550142',
      '0020 11 55501422',
      '+49 151 2345678',
      '02 2735 0000',
      '',
    ])
      expect(wrongMobile(good), good).toBe(false);
  });

  it('replaces a link that only opens a front page', () => {
    const r = sampleResume();
    r.links = [{ label: 'LinkedIn', url: 'https://www.linkedin.com/' }];
    const next = apply(r, find(r, /front page/), 'linkedin.com/in/mona.example');
    expect(next.links).toEqual([
      { label: 'linkedin.com/in/mona.example', url: 'https://linkedin.com/in/mona.example' },
    ]);
  });

  it('asks about a job that ends before it starts', () => {
    const r = sampleResume();
    Object.assign(r.experience[0]!, { start: 'Sep 2026', end: 'Jun 2025' });
    expect(find(r, /ends before/).target).toMatchObject({ at: 'dates', id: r.experience[0]!.id });
    Object.assign(r.experience[0]!, { start: 'Jun 2025', end: 'Jun 2025' });
    expect(() => find(r, /ends before/)).toThrow();
  });

  it('takes out a line and a skill that stand there twice, and ends every line the same way', () => {
    const r = sampleResume();
    const [first] = r.experience;
    const said = first!.bullets.filter(Boolean);
    first!.bullets = [...said.map((b) => b.replace(/\.$/, '')), `${said[0]!.replace(/\.$/, '')}.`];
    r.skills = [
      { id: 'a', label: 'Tools', items: 'Excel, SAP (FI, CO), Git' },
      { id: 'b', label: 'More', items: 'git, Power BI' },
    ];
    const { resume } = applySafe(r);
    expect(resume.experience[0]!.bullets).toHaveLength(said.length);
    expect(resume.skills.map((s) => s.items)).toEqual(['Excel, SAP (FI, CO), Git', 'Power BI']);
    const ends = [...resume.experience, ...resume.projects].flatMap((e) =>
      e.bullets.map((b) => b.endsWith('.')),
    );
    expect(new Set(ends).size).toBe(1);
  });
});
