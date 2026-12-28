import { expect, it } from 'vitest';
import { db, DEMO_USER_ID } from '@/mocks/db';
import { resumeFromProfile } from './fromProfile';

it('gives each job its role and company, and each project its name and tools', () => {
  const profile = db.profiles.get(DEMO_USER_ID)!;
  const r = resumeFromProfile(profile);
  expect(r.experience.length).toBeGreaterThan(0);
  for (const e of r.experience) {
    expect(e.role).not.toContain('·');
    expect(e.company).not.toBe('');
  }
  for (const p of r.projects) expect(p.name).not.toContain('·');
  expect(r.projects.some((p) => p.tech !== '')).toBe(true);
});
