import { describe, expect, it } from 'vitest';
import type { CareerField } from '@/api/common';
import { sampleResume } from '@/features/resume/samples';
import { emptyResume } from '@/features/resume/model';
import { letterFor, wordCount } from './letter';

const now = new Date('2026-12-28');
const JOBS: Record<CareerField, { title: string; company: string; text: string }> = {
  TECH: {
    title: 'Graduate Backend Engineer (m/f/d)',
    company: 'Nile Example',
    text: 'Java, Spring Boot, PostgreSQL, Docker',
  },
  FINANCE: {
    title: 'Junior Financial Analyst',
    company: 'Nile Example',
    text: 'Excel, Power BI, budgeting, SAP',
  },
  BUSINESS: {
    title: 'Marketing Specialist',
    company: '',
    text: 'Meta ads, content, Excel, Google Analytics',
  },
  MECHATRONICS: {
    title: 'Maintenance Engineer',
    company: 'Nile Example',
    text: 'PLC, preventive maintenance, AutoCAD',
  },
};

describe('a cover letter', () => {
  it.each(Object.keys(JOBS) as CareerField[])('for %s says only what the CV says', (field) => {
    const resume = sampleResume(field);
    const letter = letterFor(resume, JOBS[field], '', now);
    expect(wordCount(letter)).toBeGreaterThan(70);
    expect(wordCount(letter)).toBeLessThan(230);
    expect(letter).toContain(`Kind regards,\n${resume.name}`);
    expect(letter).not.toMatch(/undefined|\(m\/f\/d\)|\.\.|\bI i\b/);
    // Every number in it stands in the CV.
    const cv = JSON.stringify(resume);
    for (const n of letter.match(/\d[\d.,]*\d|\d/g) ?? []) expect(cv).toContain(n);
  });

  it('puts the person’s own reason before the close', () => {
    const letter = letterFor(sampleResume('TECH'), JOBS.TECH, 'Your parcel lockers are in my street', now);
    const parts = letter.split('\n\n');
    expect(parts.at(-3)).toBe('Your parcel lockers are in my street.');
  });

  it('is still a letter for an empty CV', () => {
    const letter = letterFor({ ...emptyResume(), name: 'Mona Sample' }, JOBS.BUSINESS, '', now);
    expect(
      letter.startsWith('Dear hiring team,\n\nI am applying for the Marketing Specialist position.'),
    ).toBe(true);
    expect(letter).not.toMatch(/ I am a\b/);
  });
});
