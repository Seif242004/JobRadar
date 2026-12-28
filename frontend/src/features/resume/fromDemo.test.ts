import { afterEach, expect, it } from 'vitest';
import { cvFromDemo } from './fromDemo';
import { emptyResume, type Resume } from './model';

const KEY = 'jobradar.demo:jobradar.resume.v1';
const keep = (cv: Partial<Resume>) => {
  localStorage.setItem(KEY, JSON.stringify({ ...emptyResume('FINANCE'), ...cv }));
};

afterEach(() => {
  localStorage.clear();
});

it('brings along a CV that was uploaded or pasted in the demo', () => {
  keep({ name: 'Mona Adel', origin: 'pdf' });
  expect(cvFromDemo('/JobRadar/demo/')?.name).toBe('Mona Adel');
  keep({ name: 'Mona Adel', origin: 'editor', look: 'clean' });
  expect(cvFromDemo('/JobRadar/demo/')?.name).toBe('Mona Adel');
});

it("never offers the demo's own person, a broken one, or anything where there is no demo", () => {
  keep({ name: 'Sample Person', origin: 'editor', look: 'file' });
  expect(cvFromDemo('/JobRadar/demo/')).toBeNull();
  localStorage.setItem(KEY, '{nope');
  expect(cvFromDemo('/JobRadar/demo/')).toBeNull();
  keep({ name: 'Mona Adel', origin: 'pdf' });
  expect(cvFromDemo('')).toBeNull();
});
