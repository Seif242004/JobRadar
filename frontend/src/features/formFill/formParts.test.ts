import { expect, it } from 'vitest';
import { emptyResume } from '@/features/resume/model';
import { sampleResume } from '@/features/resume/samples';
import { formParts } from './formParts';

it('cuts a CV into the boxes of a form', () => {
  const r = { ...sampleResume('FINANCE'), name: 'Mariam Fathy Sample' };
  const groups = formParts(r);
  expect(groups[0]?.parts.slice(0, 2)).toEqual([
    { label: 'First name', value: 'Mariam' },
    { label: 'Last name', value: 'Fathy Sample' },
  ]);
  expect(groups.find((g) => g.id === 'links')?.parts[0]?.label).toBe('LinkedIn');
  const job = groups.find((g) => g.id === 'exp0');
  expect(job?.title).toBe('Experience');
  expect(job?.parts.at(-1)?.value.split('\n')).toHaveLength(r.experience[0]!.bullets.length);
  // One heading for all jobs.
  expect(groups.find((g) => g.id === 'exp1')?.title).toBe('');
});

it('leaves out what the CV does not say', () => {
  expect(formParts(emptyResume())).toEqual([]);
});
