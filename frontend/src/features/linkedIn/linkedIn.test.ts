import { expect, it } from 'vitest';
import { everySample } from '@/features/resume/samples';
import { emptyResume } from '@/features/resume/model';
import { LIMITS, linkedInText } from './linkedIn';

const now = new Date('2026-12-28');

it('fits LinkedIn’s boxes and says nothing the CV does not', () => {
  for (const r of everySample()) {
    const { headline, about } = linkedInText(r, ['Accountant', 'Auditor'], now);
    expect(headline.length).toBeLessThanOrEqual(LIMITS.headline);
    expect(headline).toContain(' | ');
    expect(about.length).toBeLessThanOrEqual(LIMITS.about);
    expect(about.match(/looking for/gi)).toHaveLength(1);
    expect(about).not.toContain('Query)');
    for (const n of about.match(/\d[\d.,]*\d|\d/g) ?? []) expect(JSON.stringify(r)).toContain(n);
  }
});

it('stays empty for an empty CV', () => {
  expect(linkedInText(emptyResume(), [], now)).toEqual({ headline: '', about: '' });
});
