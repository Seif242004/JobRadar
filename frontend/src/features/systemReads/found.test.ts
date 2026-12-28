import { expect, it } from 'vitest';
import { sampleResume } from '@/features/resume/samples';
import { partsFound } from './found';

it('counts what a system gets back from the PDF, and says what is missing from the CV itself', () => {
  const cv = sampleResume();
  const same = Object.fromEntries(partsFound(cv, structuredClone(cv)).map((p) => [p.id, p]));
  for (const p of Object.values(same)) expect(p.found, p.id).toBe(p.has);
  expect(same.jobs?.has).toBe(cv.experience.length + cv.projects.length);

  const read = structuredClone(cv);
  read.email = '';
  read.experience.pop();
  const parts = partsFound({ ...cv, phone: '' }, read);
  const of = (id: string) => parts.find((p) => p.id === id);
  expect(of('email')).toMatchObject({ has: 1, found: 0 });
  expect(of('phone')).toMatchObject({ has: 0 });
  expect(of('jobs')?.found).toBe((of('jobs')?.has ?? 0) - 1);
});
