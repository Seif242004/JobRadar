import { describe, expect, it } from 'vitest';
import { flagValues } from '@/api/profile';
import { CAREER_FIELDS } from '@/api/common';
import { analyze } from './ats';
import { sampleResume } from './samples';
import { hasTemplateText } from './toProfile';

describe('the sample CV of each field', () => {
  it.each(CAREER_FIELDS)('%s reads well to the check and is known as a sample', (field) => {
    const cv = sampleResume(field);
    expect(analyze(cv).score).toBeGreaterThanOrEqual(85);
    expect(hasTemplateText(cv)).toBe(true);
    expect(hasTemplateText({ ...cv, name: 'Someone Else' })).toBe(true);
  });

  it('says plain "Skills" outside engineering', () => {
    expect(CAREER_FIELDS.map((field) => sampleResume(field).headings.skills)).toEqual([
      undefined,
      'Skills',
      'Skills',
      undefined,
    ]);
  });
});

it('keeps a number with a comma whole in a suggestion', () => {
  expect(flagValues({ flagDetails: ['NEW_NUMBER: 20,000, 38%, 1,250,000, 5'] }, 'NEW_NUMBER')).toEqual([
    '20,000',
    '38%',
    '1,250,000',
    '5',
  ]);
});
