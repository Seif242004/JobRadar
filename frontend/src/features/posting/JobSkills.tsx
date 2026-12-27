import { useMemo } from 'react';
import { Link } from 'react-router';
import { Icon } from '@/components/ui/Icon';
import { useCvLibrary, versionName } from '@/features/resume/library';
import { asWritten, rankVersions, skillsFor, type JobForTailoring } from '@/features/resume/tailor';
import { en } from '@/i18n/en';
import { resume as resumeText } from '@/i18n/resume';
import { fmt } from '@/i18n/fmt';

const t = en.posting.skills;

/**
 * The skills the job names, split into the ones your best-fitting CV already shows and the ones it
 * does not, so the fit can be read at a glance before reading the whole posting.
 */
export function JobSkills({ job }: { job: JobForTailoring }) {
  const versions = useCvLibrary();
  const best = useMemo(() => rankVersions(versions, job)[0], [versions, job]);
  const split = useMemo(() => {
    if (!best) return null;
    const { have, missing } = skillsFor(best.version.resume, job);
    const shown = (k: string) => asWritten(k, `${job.title}\n${job.text}`);
    return { have: have.map(shown), missing: missing.map(shown) };
  }, [best, job]);
  if (!best || !split || split.have.length + split.missing.length === 0) return null;
  const name = versionName(best.version, versions.indexOf(best.version), resumeText.library.first);
  return (
    <section aria-labelledby="job-skills" className="flex flex-col gap-3">
      <div>
        <h2 id="job-skills" className="text-xl font-semibold">
          {t.title}
        </h2>
        <p className="text-sm text-ink-3">{fmt(t.lede, { cv: name })}</p>
      </div>
      <div className="grid gap-4 sm:grid-cols-2">
        <SkillList label={fmt(t.have, { n: split.have.length })} items={split.have} found />
        <SkillList label={fmt(t.missing, { n: split.missing.length })} items={split.missing} found={false} />
      </div>
      {split.missing.length > 0 && (
        <p className="text-sm text-ink-3">
          {t.missingHint}{' '}
          <Link to="/cv" className="font-medium text-accent-strong hover:underline">
            {t.openStudio}
          </Link>
        </p>
      )}
    </section>
  );
}

function SkillList({ label, items, found }: { label: string; items: string[]; found: boolean }) {
  return (
    <div className="flex flex-col gap-1.5 rounded-sm border border-line p-3">
      <h3 className="text-sm font-medium text-ink-2">{label}</h3>
      {items.length === 0 ? (
        <p className="text-sm text-ink-3">{found ? t.noneHave : t.noneMissing}</p>
      ) : (
        <ul className="flex flex-wrap gap-x-3 gap-y-1 text-sm">
          {items.slice(0, 16).map((k) => (
            <li
              key={k}
              className={found ? 'flex items-center gap-1 text-ink' : 'flex items-center gap-1 text-ink-2'}
            >
              <Icon
                name={found ? 'check' : 'x'}
                size={12}
                className={found ? 'text-success' : 'text-ink-3'}
              />
              {k}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
