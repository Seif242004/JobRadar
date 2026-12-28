import { bare } from '@/features/resume/page/editFlow';
import type { Resume } from '@/features/resume/model';
import { splitItems } from '@/features/resume/tailor';
import type { systemReads as t } from '@/i18n/systemReads';

export interface Part {
  id: keyof typeof t.parts;
  /** How many of the CV's own there are, and how many a system gets back. */
  has: number;
  found: number;
  value: string;
}

/** Sets what was read back from the PDF beside what the CV says, part by part. */
export function partsFound(cv: Resume, read: Resume): Part[] {
  const one = (id: Part['id'], a: string, b: string): Part => ({
    id,
    has: a.trim() ? 1 : 0,
    found: a.trim() && bare(a) === bare(b) ? 1 : 0,
    value: b.trim(),
  });
  const many = (id: Part['id'], a: string[], b: string[]): Part => {
    const got = b.map(bare);
    const own = a.map(bare).filter(Boolean);
    return { id, has: own.length, found: own.filter((x) => got.includes(x)).length, value: '' };
  };
  const work = (r: Resume) => [...r.experience.map((e) => e.role), ...r.projects.map((p) => p.name)];
  const skills = (r: Resume) => r.skills.flatMap((s) => splitItems(s.items));
  return [
    one('name', cv.name, read.name),
    one('email', cv.email, read.email),
    one('phone', cv.phone, read.phone),
    one('location', cv.location, read.location),
    many('jobs', work(cv), work(read)),
    many(
      'schools',
      cv.education.map((e) => e.school),
      read.education.map((e) => e.school),
    ),
    many('skills', skills(cv), skills(read)),
  ];
}
