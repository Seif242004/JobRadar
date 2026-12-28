import { headlineOf } from '@/features/coldEmail/draft';
import { deeds, listed } from '@/features/coverLetter/letter';
import type { Resume } from '@/features/resume/model';
import { splitItems } from '@/features/resume/tailor';

/** What LinkedIn takes in each box. */
export const LIMITS = { headline: 220, about: 2600 } as const;

const capital = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);
/** "Excel (pivot tables, Power Query)" is "Excel" in a headline. */
const skillsOf = (r: Resume) =>
  r.skills
    // One from each group in turn, so the headline is not five of a kind.
    .map((g) => splitItems(g.items.replace(/\s*\([^)]*\)/g, '')).map((s) => s.trim()))
    .reduce<string[][]>((rows, items) => {
      items.forEach((s, i) => (rows[i] ??= []).push(s));
      return rows;
    }, [])
    .flat()
    .filter(Boolean);

/** A headline and an About made of what the CV says, and the roles the person told JobRadar they want. */
export function linkedInText(r: Resume, roles: readonly string[] = [], now = new Date()) {
  // The title people gave themselves says it best.
  const who = r.headline.trim() || capital(headlineOf(r, now));
  const skills = skillsOf(r);
  let headline = who;
  for (let n = Math.min(4, skills.length); n > 0; n--) {
    const next = [who, skills.slice(0, n).join(', ')].filter(Boolean).join(' | ');
    if (next.length <= LIMITS.headline) {
      headline = next;
      break;
    }
  }
  const city = r.location.split(',')[0]?.trim() ?? '';
  const wanted = roles.filter((x) => x.trim()).slice(0, 2);
  const about = [
    r.summary.trim() || (who && `${who}.`),
    deeds(r, { title: '', company: '', text: '' }).join(' '),
    skills.length > 0 && `I work with ${listed(skills.slice(0, 8))}.`,
    // A summary that says it already need not say it twice.
    wanted.length > 0 &&
      !/looking for|seeking/i.test(r.summary) &&
      `I am looking for a role as ${wanted.map((x) => `${/^[aeiou]/i.test(x) ? 'an' : 'a'} ${x}`).join(' or ')}${city ? ` in ${city}` : ''}.`,
  ]
    .filter((x): x is string => Boolean(x))
    .join('\n\n')
    .slice(0, LIMITS.about);
  return { headline: headline.slice(0, LIMITS.headline), about };
}
