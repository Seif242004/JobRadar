import { useQueries } from '@tanstack/react-query';
import { useMemo, useState } from 'react';
import { ingestionApi } from '@/api/ingestion';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { Panel } from '@/components/ui/Page';
import { Spinner } from '@/components/ui/Spinner';
import { useToast } from '@/components/ui/toastContext';
import { addSkill } from '@/features/resume/addSkill';
import { withRead } from '@/features/resume/model';
import { useResume } from '@/features/resume/storage';
import { cv } from '@/i18n/cv';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { resume as resumeText } from '@/i18n/resume';
import { skillsAsked } from './skillGap';

const t = cv.gap;
export const COMPARED = 8;

/**
 * What the person's best matches ask for again and again, beside what their CV names. Read only when they
 * ask for it: it opens eight postings, which are then kept like any job they open.
 */
export function SkillGap({ postingIds }: { postingIds: string[] }) {
  const toast = useToast();
  const [resume, setResume] = useResume();
  const [asked, setAsked] = useState(false);
  const ids = postingIds.slice(0, COMPARED);
  const jobs = useQueries({
    queries: ids.map((id) => ({
      queryKey: qk.posting(id),
      queryFn: ({ signal }: { signal: AbortSignal }) => ingestionApi.posting(id, signal),
      enabled: asked,
      staleTime: Infinity,
    })),
  });
  const waiting = asked && jobs.some((j) => j.isLoading);
  const texts = jobs.flatMap((j) => (j.data?.description ? [`${j.data.title}\n${j.data.description}`] : []));
  const key = texts.length;
  const skills = useMemo(
    () => (resume && asked && !waiting ? skillsAsked(resume, texts) : []),
    // The texts of a set of postings only grow; their number says when to look again.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [resume, asked, waiting, key],
  );
  if (!resume || ids.length < 2) return null;

  const add = (term: string, name: string) => {
    const before = resume;
    if (!setResume(withRead(addSkill(resume, term, name), resume))) {
      toast.show(resumeText.saveFailed, 'error', { durationMs: 10000 });
      return;
    }
    toast.show(fmt(resumeText.ats.added, { skill: name }), 'success', {
      action: { label: en.app.undo, onClick: () => setResume(before) },
    });
  };
  const have = skills.filter((s) => s.have).length;

  return (
    <section aria-labelledby="cv-gap-title" className="flex flex-col gap-3">
      <div className="flex flex-col gap-1">
        <h2 id="cv-gap-title" className="text-xl font-semibold">
          {t.title}
        </h2>
        <p className="text-ink-2">{fmt(t.lede, { n: ids.length })}</p>
      </div>
      {!asked ? (
        <Button className="self-start" onClick={() => setAsked(true)}>
          {t.start}
        </Button>
      ) : waiting ? (
        <p className="flex items-center gap-2 text-sm text-ink-2" role="status">
          <Spinner size={16} /> {t.reading}
        </p>
      ) : skills.length === 0 ? (
        <p className="text-ink-2" role="status">
          {t.none}
        </p>
      ) : (
        <Panel className="overflow-hidden">
          <p className="px-4 py-3 font-medium text-ink" role="status">
            {have === skills.length ? fmt(t.all, { n: have }) : fmt(t.result, { have, of: skills.length })}
          </p>
          <ul className="grid border-t border-line sm:grid-cols-2">
            {skills.map((s) => (
              <li
                key={s.term}
                className="flex min-h-12 items-center gap-2 border-b border-line px-4 py-1.5 text-sm"
              >
                <Icon
                  name={s.have ? 'check' : 'x'}
                  size={14}
                  className={s.have ? 'shrink-0 text-success' : 'shrink-0 text-hot'}
                />
                <span className="min-w-0 flex-1">
                  <span className="text-ink">{s.name}</span>{' '}
                  <span className="text-ink-3">{fmt(t.jobs, { n: s.jobs, of: texts.length })}</span>
                </span>
                {s.have ? (
                  <span className="sr-only">{t.inCv}</span>
                ) : (
                  <Button
                    size="sm"
                    variant="ghost"
                    aria-label={fmt(resumeText.ats.haveLabel, { skill: s.name })}
                    onClick={() => add(s.term, s.name)}
                  >
                    {resumeText.ats.have}
                  </Button>
                )}
              </li>
            ))}
          </ul>
          {have < skills.length && <p className="px-4 py-3 text-sm text-ink-3">{t.hint}</p>}
        </Panel>
      )}
    </section>
  );
}
