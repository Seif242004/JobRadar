import { emptyEducation, emptyExperience, emptyProject, sectionOrder, type Resume } from '../model';

/** Something the person did, as they fill it in: a job or training, a project, or a place of study. */
export interface EntryDraft {
  kind: 'work' | 'project' | 'education';
  title: string;
  place: string;
  start: string;
  end: string;
  /** One thing they did per line. */
  lines: string;
}

export const emptyDraft = (kind: EntryDraft['kind']): EntryDraft => ({
  kind,
  title: '',
  place: '',
  start: '',
  end: '',
  lines: '',
});

const WORK = /\b(?:training|internship|intern|trainee|volunteer\w*|part[- ]time|assistant)\b/i;

/**
 * Work the CV already names outside an Experience section, such as "Summer training at Nile Motors (August
 * 2025)" under Courses, so the person starts from their own words instead of an empty form.
 */
export function mentionedWork(r: Resume): EntryDraft | null {
  for (const x of r.extra)
    for (const line of x.text.split('\n')) {
      const own = line.replace(/^\s*[•*–-]\s*/, '').replace(/\.\s*$/, '');
      const m = /^(.{3,60}?)\s+(?:at|in|with)\s+(.{2,60}?)\s*(?:[,(–-]\s*([^()]*\d{4})\)?)?$/i.exec(own);
      if (!m?.[1] || !m[2] || !WORK.test(m[1])) continue;
      const [start, end] = (m[3] ?? '').split(/\s*[–—-]\s*/);
      return {
        ...emptyDraft('work'),
        title: m[1].trim(),
        place: m[2].trim(),
        start: end ? (start ?? '') : '',
        end: end ?? start ?? '',
      };
    }
  return null;
}

/** The order with a new section where readers look for it: work and projects right after the education. */
function placed(r: Resume, key: 'education' | 'experience' | 'projects'): string[] {
  const order = sectionOrder(r);
  // A section that was empty until now has no place on the page yet.
  if (r.order.includes(key) && r[key].length > 0) return order;
  // Only what is on the page: sections the CV does not have stand at the end of the order.
  const shown = (k: string) => r.order.includes(k) && (k === 'summary' ? r.summary.trim() !== '' : true);
  const rest = order.filter((k) => k !== key);
  const before = key === 'education' ? ['summary'] : ['summary', 'education', 'experience'];
  const at = Math.max(-1, ...before.filter((k) => k !== key && shown(k)).map((k) => rest.indexOf(k)));
  return [...rest.slice(0, at + 1), key, ...rest.slice(at + 1)];
}

/** The CV with the entry in it, first in its section. */
export function withEntry(r: Resume, d: EntryDraft): Resume {
  const text = (s: string) => s.trim();
  const dates = { start: text(d.start), end: text(d.end) };
  if (d.kind === 'education')
    return {
      ...r,
      order: placed(r, 'education'),
      education: [
        { ...emptyEducation(), degree: text(d.title), school: text(d.place), ...dates },
        ...r.education,
      ],
    };
  const bullets = d.lines
    .split('\n')
    .map((l) => l.replace(/^\s*[•*–-]\s*/, '').trim())
    .filter(Boolean);
  const own = { ...dates, bullets: bullets.length ? bullets : [''] };
  return d.kind === 'project'
    ? {
        ...r,
        order: placed(r, 'projects'),
        projects: [{ ...emptyProject(), name: text(d.title), tech: text(d.place), ...own }, ...r.projects],
      }
    : {
        ...r,
        order: placed(r, 'experience'),
        experience: [
          { ...emptyExperience(), role: text(d.title), company: text(d.place), ...own },
          ...r.experience,
        ],
      };
}
