import { coveredByAnother, extractKeywords, mentionsAny, normalize } from '@/features/resume/keywords';
import { resumeToText, type Resume } from '@/features/resume/model';
import { asWritten } from '@/features/resume/tailor';

export interface AskedSkill {
  term: string;
  /** As a posting spells it. */
  name: string;
  /** How many of the jobs name it. */
  jobs: number;
  have: boolean;
}

const MOST = 14;
const capital = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);

/** The skills several jobs name, the most asked first, and whether the CV names each. */
export function skillsAsked(resume: Resume, texts: readonly string[]): AskedSkill[] {
  const cv = normalize(resumeToText(resume));
  const asked = new Map<string, { name: string; jobs: number; covered: number }>();
  for (const text of texts) {
    const terms = extractKeywords(text)
      .filter((k) => k.weight === 2)
      .map((k) => k.term);
    for (const term of terms) {
      const was = asked.get(term) ?? { name: capital(asWritten(term, text)), jobs: 0, covered: 0 };
      // "SAP or Oracle" is met by a CV with SAP, so Oracle is not missing for that job.
      const covered = coveredByAnother(text, cv, term, terms) ? 1 : 0;
      asked.set(term, { ...was, jobs: was.jobs + 1, covered: was.covered + covered });
    }
  }
  const several = texts.length >= 4 ? 2 : 1;
  return [...asked]
    .map(([term, { name, jobs, covered }]) => ({
      term,
      name,
      jobs,
      have: mentionsAny(cv, term) || covered === jobs,
    }))
    .filter((s) => s.jobs >= several)
    .sort((a, b) => b.jobs - a.jobs || Number(a.have) - Number(b.have) || a.name.localeCompare(b.name))
    .slice(0, MOST);
}
