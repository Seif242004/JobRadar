import type { BulletInput, CvHeader, Profile } from '@/api/profile';
import { filled, sampleResume, type Resume } from './model';

/** The CV's lines as bullets for the bullet bank, which tailoring and matching read from. */
export function bulletsFromResume(r: Resume): BulletInput[] {
  const out: BulletInput[] = [];
  for (const e of r.experience) {
    const group = [e.role.trim(), e.company.trim()].filter(Boolean).join(' — ');
    for (const text of filled(e.bullets)) out.push({ section: 'EXPERIENCE', group: group || null, text });
  }
  for (const p of r.projects) {
    for (const text of filled(p.bullets))
      out.push({ section: 'PROJECT', group: p.name.trim() || null, text });
  }
  for (const s of r.skills) {
    if (s.items.trim())
      out.push({ section: 'SKILL', group: null, text: `${s.label.trim() || 'Skills'}: ${s.items.trim()}` });
  }
  return out;
}

const normal = (s: string) => s.toLowerCase().replace(/\s+/g, ' ').trim();

/** Bullets from the CV that the profile does not have yet, matched on their text. */
export function newBullets(r: Resume, profile: Profile | undefined): BulletInput[] {
  const have = new Set(
    (profile?.bullets ?? []).filter((b) => b.status !== 'ARCHIVED').map((b) => normal(b.text)),
  );
  return bulletsFromResume(r).filter((b) => !have.has(normal(b.text)));
}

const SAMPLE_LINES = new Set(bulletsFromResume(sampleResume()).map((b) => normal(b.text)));

/** True while any line is still the template's sample text, which is not the person's own. */
export function hasTemplateText(r: Resume): boolean {
  return (
    r.name.trim() === sampleResume().name ||
    bulletsFromResume(r).some((b) => SAMPLE_LINES.has(normal(b.text)))
  );
}

/** The CV's header in the profile's shape, to prefill the Header step. */
export function headerFromResume(r: Resume): Partial<CvHeader> {
  return {
    fullName: r.name || null,
    email: r.email || null,
    phone: r.phone || null,
    location: r.location || null,
    links: r.links
      .filter((l) => l.url.trim())
      .map((l) => ({ label: l.label.trim() || l.url, url: l.url.trim() })),
    education: r.education.map((e) => ({
      school: e.school || null,
      degree: e.degree || null,
      start: e.start || null,
      end: e.end || null,
      details: e.details || null,
    })),
  };
}
