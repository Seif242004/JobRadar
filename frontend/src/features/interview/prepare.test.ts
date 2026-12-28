import { beforeEach, describe, expect, it } from 'vitest';
import { emptyResume } from '@/features/resume/model';
import { sampleResume } from '@/features/resume/samples';
import { keepReady, questionsFor, readyFor } from './prepare';
import { FIELD_QUESTIONS } from './questions';

const now = new Date('2026-12-28');
const job = {
  title: 'Junior Accountant',
  company: 'Sahel Insurance',
  text: 'Junior Accountant\nBank reconciliations, accounts payable, SAP and Excel. IFRS knowledge is a plus.',
};

describe('interview questions', () => {
  it('come from the job and from the person’s own lines', () => {
    const resume = sampleResume('FINANCE');
    const all = questionsFor({ job, resume, fields: ['FINANCE'], now });
    expect(all.some((q) => q.ask.includes('Sahel Insurance'))).toBe(true);
    const about = all.filter((q) => q.group === 'cv');
    expect(about.length).toBeGreaterThan(0);
    const lines = [...resume.experience, ...resume.projects].flatMap((e) => e.bullets);
    for (const q of about)
      expect(lines.some((l) => q.ask.includes(l.replace(/\.$/, '').slice(0, 40)))).toBe(true);
    expect(all.some((q) => q.group === 'field' && q.ask.includes('reconcile'))).toBe(true);
    // Nothing about another field's work.
    const other = new Set(FIELD_QUESTIONS.filter((f) => f.field !== 'FINANCE').map((f) => f.ask));
    expect(all.filter((q) => other.has(q.ask))).toEqual([]);
    expect(new Set(all.map((q) => q.id)).size).toBe(all.length);
  });

  it('ask what the title is about even when the person chose another field', () => {
    const all = questionsFor({
      job: { title: 'PLC Automation Engineer', company: '', text: 'PLC Automation Engineer\nSiemens S7' },
      resume: null,
      fields: ['TECH'],
      now,
    });
    expect(all.find((q) => q.group === 'field')?.ask).toMatch(/PLC|emergency stop/);
    expect(all.some((q) => q.ask === 'Why do you want this job?')).toBe(true);
  });

  it('name a missing skill without claiming it', () => {
    const resume = { ...emptyResume(), name: 'Mona Sample' };
    const q = questionsFor({ job, resume, fields: ['FINANCE'], now }).find((x) => x.id === 'job:missing');
    expect(q?.ask).toMatch(/^The job asks for .*Excel/);
    expect(q?.cover.join(' ')).toMatch(/does not show it/);
  });

  it('gives the pay the job states', () => {
    const q = questionsFor({ job, resume: null, fields: ['FINANCE'], pay: 'EGP 12,000', now });
    expect(q.at(-1)?.cover.at(-1)).toContain('EGP 12,000');
  });
});

describe('what is ready', () => {
  beforeEach(() => localStorage.clear());
  it('is kept per job for the last 20 jobs', () => {
    for (let i = 0; i < 25; i++) keepReady(`p${i}`, ['a']);
    expect(readyFor('p24')).toEqual(['a']);
    expect(readyFor('p1')).toEqual([]);
    keepReady('p24', []);
    expect(readyFor('p24')).toEqual([]);
  });
  it('survives a broken store', () => {
    localStorage.setItem('jobradar.interview.v1', '{oops');
    expect(readyFor('p1')).toEqual([]);
  });
});
