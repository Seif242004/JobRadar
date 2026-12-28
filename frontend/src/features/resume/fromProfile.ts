import { chosenFields } from '@/features/onboarding/careerFields';
import type { Profile } from '@/api/profile';
import { emptyResume, newId, type Resume } from './model';

/**
 * Builds a CV from what the profile already holds: the header, and confirmed bullets grouped by the
 * role or project they belong to. Archived and draft bullets are left out.
 */
export function resumeFromProfile(profile: Profile): Resume {
  const h = profile.header;
  const r = emptyResume(chosenFields(profile.preferences.fields)[0]);
  r.name = h.fullName ?? '';
  r.email = h.email ?? '';
  r.phone = h.phone ?? '';
  r.location = h.location ?? '';
  r.links = h.links.map((l) => ({
    label: l.label.trim() ? l.label : l.url.replace(/^https?:\/\/(www\.)?/, ''),
    url: l.url,
  }));
  r.education = h.education.map((e) => ({
    id: newId('edu'),
    school: e.school ?? '',
    location: '',
    degree: e.degree ?? '',
    start: e.start ?? '',
    end: e.end ?? '',
    details: e.details ?? '',
  }));

  const active = profile.bullets.filter((b) => b.status === 'ACTIVE').sort((a, b) => a.position - b.position);
  const groupMeta = new Map(h.groups.map((g) => [g.name, g]));
  const byGroup = (section: 'EXPERIENCE' | 'PROJECT') => {
    const groups = new Map<string, string[]>();
    for (const b of active.filter((x) => x.section === section)) {
      const fallback = section === 'EXPERIENCE' ? 'Experience' : 'Project';
      const named = b.group?.trim();
      const key = named?.length ? named : fallback;
      groups.set(key, [...(groups.get(key) ?? []), b.text]);
    }
    return [...groups.entries()];
  };

  r.experience = byGroup('EXPERIENCE').map(([group, bullets]) => {
    const meta = groupMeta.get(group);
    const [role, company] = splitGroup(group);
    const [start, end] = splitDates(meta?.dates ?? '');
    return {
      id: newId('exp'),
      role,
      company: company || (meta?.subtitle ?? ''),
      team: company ? (meta?.subtitle ?? '') : '',
      location: '',
      start,
      end,
      bullets,
    };
  });
  r.projects = byGroup('PROJECT').map(([group, bullets]) => {
    const meta = groupMeta.get(group);
    // "Graduation Project, 2026" is what kind of project it was, then its date.
    const [, kind = '', dates = ''] = /^(?:(\D{3,40}?),\s*)?(.*)$/.exec(meta?.dates ?? '') ?? [];
    const [start, end] = splitDates(dates);
    // "Parcel Tracker · Java, Docker": what it was built with stands in the name.
    const [name = group, ...tech] = group.split(/\s+·\s+/);
    return {
      id: newId('prj'),
      name,
      tech: [...tech, meta?.subtitle ?? ''].filter(Boolean).join(', '),
      kind,
      start,
      end,
      link: '',
      bullets,
    };
  });
  r.skills = active
    .filter((b) => b.section === 'SKILL')
    .map((b) => {
      const m = /^([^:]{2,30}):\s*(.+)$/.exec(b.text);
      return {
        id: newId('skl'),
        label: m ? (m[1] ?? '').trim() : 'Skills',
        items: m ? (m[2] ?? '').trim() : b.text,
      };
    });
  return r;
}

/** "Backend Intern — Valeo", "Backend Intern · Valeo", "Backend Intern at Valeo", "Backend Intern, Valeo". */
function splitGroup(group: string): [string, string] {
  const m = /^(.*?)\s+(?:—|·|–|-|at|@|\|)\s+(.*)$/i.exec(group) ?? /^(.*?),\s+(.*)$/.exec(group);
  return m ? [(m[1] ?? '').trim(), (m[2] ?? '').trim()] : [group, ''];
}

function splitDates(dates: string): [string, string] {
  const parts = dates.split(/\s*(?:–|—|-|to)\s*/);
  const [start = dates, end = ''] = parts.length >= 2 ? parts : [dates];
  return [start, end];
}
