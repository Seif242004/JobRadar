import { expect, it } from 'vitest';
import { emptyResume } from '@/features/resume/model';
import { skillsAsked } from './skillGap';

const resume = {
  ...emptyResume(),
  skills: [{ id: 's', label: 'Tools', items: 'Excel, SAP' }],
};
const jobs = [
  'Accountant. Excel and SAP or Oracle. Power BI is a plus.',
  'Junior Accountant. Excel, Power BI, IFRS.',
  'Analyst. Power BI, Excel.',
  'Clerk. Word.',
];

it('counts jobs, not mentions, and says what the CV has', () => {
  const asked = skillsAsked(resume, jobs);
  const by = (term: string) => asked.find((s) => s.term === term);
  expect(by('power bi')).toMatchObject({ name: 'Power BI', jobs: 3, have: false });
  expect(by('excel')).toMatchObject({ jobs: 3, have: true });
  // Named once among four jobs: not what they ask for most.
  expect(by('ifrs')).toBeUndefined();
  // What is missing comes first among equals.
  expect(asked[0]?.term).toBe('power bi');
});

it('does not miss Oracle when the job takes SAP instead', () => {
  expect(skillsAsked(resume, [jobs[0]!]).find((s) => s.term === 'oracle')?.have).toBe(true);
});
