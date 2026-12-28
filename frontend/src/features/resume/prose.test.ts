import { describe, expect, it } from 'vitest';
import { readProse, sentencesOf } from './prose';

describe('a CV written in sentences', () => {
  it('finds jobs, study, skills and languages, and keeps the rest as it was said', () => {
    const cv = readProse([
      'I am a mechanical engineer graduated from Alexandria Technical University in 2024 with grade good. ' +
        'I worked at Coast Pumps as a maintenance trainee from July 2024 to December 2024, where I was responsible for fixing pumps. ' +
        'Before that I had summer training at Port Steel in August 2023.',
      'I know AutoCAD, SolidWorks and MS Office. I speak Arabic and good English.',
      'I finished my military service.',
    ]);
    expect(cv.jobs).toEqual([
      {
        role: 'Maintenance trainee',
        company: 'Coast Pumps',
        start: 'July 2024',
        end: 'December 2024',
        bullets: ['I was responsible for fixing pumps'],
      },
      { role: 'Summer training', company: 'Port Steel', start: '', end: 'August 2023', bullets: [] },
    ]);
    expect(cv.schools).toEqual([
      {
        school: 'Alexandria Technical University',
        degree: '',
        start: '',
        end: '2024',
        details: 'Grade: Good',
      },
    ]);
    expect(cv.skills).toEqual(['AutoCAD', 'SolidWorks', 'MS Office']);
    expect(cv.languages).toEqual(['Arabic', 'English (good)']);
    expect(cv.rest).toEqual(['I am a mechanical engineer.', 'I finished my military service.']);
  });

  it('reads a job named before its company, and one that still goes on', () => {
    const { jobs } = readProse(['I work as an accountant at Karnak Traders since March 2025.']);
    expect(jobs).toEqual([
      { role: 'Accountant', company: 'Karnak Traders', start: 'March 2025', end: 'Present', bullets: [] },
    ]);
  });

  it('makes nothing of a sentence that names no company', () => {
    const cv = readProse(['I worked in July 2024 on my graduation project.', 'I like to work with people.']);
    expect(cv.jobs).toEqual([]);
    expect(cv.rest).toHaveLength(2);
  });

  it('does not end a sentence at “Co.”', () => {
    expect(sentencesOf('Served Delta Juice Co. Cairo daily. Kept the books.')).toHaveLength(2);
  });
});
