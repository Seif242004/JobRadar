import type { CvLineRequest } from '@/api/tailoring';
import type { Resume } from '../model';
import type { Finding } from './review';

/** What would be sent for a finding, or null where there is no line to reword. */
export function lineOf(r: Resume, f: Finding): CvLineRequest | null {
  const { target } = f;
  const fixed = f.how.kind === 'act' || f.how.kind === 'edit';
  if (fixed || f.before.trim().split(/\s+/).length < 3) return null;
  if (target.at === 'summary') return { kind: 'SUMMARY', text: r.summary.trim() };
  if (target.at !== 'bullet') return null;
  const line = r[target.list].find((e) => e.id === target.id)?.bullets[target.i]?.trim();
  if (!line) return null;
  const title =
    target.list === 'experience'
      ? r.experience.find((e) => e.id === target.id)?.role
      : r.projects.find((e) => e.id === target.id)?.name;
  return { kind: 'BULLET', text: line, ...(title?.trim() ? { title: title.trim() } : {}) };
}
