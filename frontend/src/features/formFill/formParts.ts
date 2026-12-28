import { filled, type Resume } from '@/features/resume/model';
import { formFill as t } from '@/i18n/formFill';

export interface FormPart {
  label: string;
  value: string;
}
export interface FormGroup {
  id: string;
  title: string;
  parts: FormPart[];
}

const f = t.fields;
const lines = (bullets: string[]) =>
  filled(bullets)
    .map((b) => `• ${b}`)
    .join('\n');

/** The CV cut into the boxes application forms have, in their order; empty ones are left out. */
export function formParts(r: Resume): FormGroup[] {
  const [first = '', ...rest] = r.name.trim().split(/\s+/);
  const groups: [id: string, title: string, parts: [string, string][]][] = [
    [
      'you',
      t.groups.you,
      [
        [f.first, first],
        [f.last, rest.join(' ')],
        [f.headline, r.headline],
        [f.email, r.email],
        [f.phone, r.phone],
        [f.location, r.location],
      ],
    ],
    [
      'links',
      t.groups.links,
      r.links.map((l) => [
        known(l.url) ?? (l.label.trim() && !l.label.includes('.') ? l.label : t.fields.site),
        l.url || l.label,
      ]),
    ],
    ...r.experience.map((e, i): (typeof groups)[number] => [
      `exp${i}`,
      i === 0 ? t.groups.experience : '',
      [
        [f.role, e.role],
        [f.company, e.company],
        [f.place, e.location],
        [f.start, e.start],
        [f.end, e.end],
        [f.text, lines(e.bullets)],
      ],
    ]),
    ...r.education.map((e, i): (typeof groups)[number] => [
      `edu${i}`,
      i === 0 ? t.groups.education : '',
      [
        [f.school, e.school],
        [f.degree, e.degree],
        [f.start, e.start],
        [f.end, e.end],
        [f.details, e.details],
      ],
    ]),
    ...r.projects.map((p, i): (typeof groups)[number] => [
      `prj${i}`,
      i === 0 ? t.groups.projects : '',
      [
        [f.project, p.name],
        [f.text, lines(p.bullets)],
      ],
    ]),
    [
      'skills',
      t.groups.skills,
      [
        [
          f.all,
          r.skills
            .map((s) => s.items.trim())
            .filter(Boolean)
            .join(', '),
        ],
      ],
    ],
    ['summary', t.groups.summary, [[f.summary, r.summary]]],
  ];
  return groups
    .map(([id, title, parts]) => ({
      id,
      title,
      parts: parts.map(([label, value]) => ({ label, value: value.trim() })).filter((p) => p.value !== ''),
    }))
    .filter((g) => g.parts.length > 0);
}

/** "https://www.linkedin.com/in/x" is asked for as "LinkedIn". */
function known(url: string): string | null {
  const host = url
    .trim()
    .replace(/^https?:\/\//i, '')
    .replace(/^(?:www|[a-z]{2})\./i, '')
    .split('/')[0]
    ?.toLowerCase();
  if (host === 'linkedin.com') return 'LinkedIn';
  if (host === 'github.com') return 'GitHub';
  if (host === 'behance.net') return 'Behance';
  return null;
}
