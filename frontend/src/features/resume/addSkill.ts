import { asWritten } from './tailor';
import { newId, type Resume } from './model';

/** Groups that hold any kind of skill, so one more fits whatever it is. */
const GENERAL = /tool|software|technolog|technical|other|skills|programs|platform/i;

/**
 * The CV with one more skill the person says they have, spelled as the job spells it: in a general group
 * when there is one, else in the last. Its place on the page and every other word stay as they are.
 */
export function addSkill(r: Resume, term: string, jobText: string): Resume {
  const skill = asWritten(term, jobText);
  const filled = r.skills.filter((s) => s.items.trim());
  const into =
    filled.find((s) => GENERAL.test(s.label)) ?? filled.find((s) => !s.label.trim()) ?? filled.at(-1);
  if (!into) return { ...r, skills: [{ id: newId('skl'), label: '', items: skill }] };
  // The separator the CV already uses: commas, bars, dots or semicolons.
  const separator = /\s[|•·]\s|;\s*/.exec(into.items)?.[0] ?? ', ';
  return {
    ...r,
    skills: r.skills.map((s) =>
      s.id === into.id ? { ...s, items: `${s.items.trim().replace(/[.,;]$/, '')}${separator}${skill}` } : s,
    ),
  };
}
