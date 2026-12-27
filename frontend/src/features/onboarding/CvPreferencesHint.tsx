import { useQuery } from '@tanstack/react-query';
import { useEffect, useRef } from 'react';
import { profileApi, type CvPreferences } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { en } from '@/i18n/en';
import { onboarding as onboardingText } from '@/i18n/onboarding';
import { fmt } from '@/i18n/fmt';
import { applyCvPreferences, matchesCv, type PreferencesFormValue } from './prefsForm';

const t = onboardingText.fromCv;

function stageLine(s: CvPreferences): string {
  const year = s.graduationYear ?? undefined;
  if (s.stage === 'STUDENT') return year ? fmt(t.studentYear, { year }) : t.student;
  if (s.stage === 'GRADUATE' && year) return fmt(t.graduate, { year });
  return t.stageUnknown;
}

/**
 * "Suggested from your CV": roles from the CV's skills, levels and job types from whether its
 * education is finished. With autoFill (a fresh account in onboarding) the suggestion goes straight
 * into the form once; otherwise the user takes it with one tap. The form stays fully editable.
 */
export function CvPreferencesHint({
  value,
  onChange,
  autoFill = false,
}: {
  value: PreferencesFormValue;
  onChange: (v: PreferencesFormValue) => void;
  autoFill?: boolean;
}) {
  const suggestion = useQuery({
    queryKey: qk.cvPreferences,
    queryFn: ({ signal }) => profileApi.preferencesFromCv(signal),
    staleTime: 0,
  });
  const s = suggestion.data;
  const filled = useRef(false);

  useEffect(() => {
    if (!autoFill || filled.current || !s || s.roles.length + s.levels.length + s.jobTypes.length === 0)
      return;
    filled.current = true;
    onChange(applyCvPreferences(value, s));
  }, [autoFill, s, value, onChange]);

  if (!s || s.roles.length + s.levels.length + s.jobTypes.length === 0) return null;
  const inUse = matchesCv(value, s);

  return (
    <div className="rounded-md border border-line bg-raised p-4 text-sm" aria-live="polite">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <h3 className="font-sans text-base font-semibold tracking-normal">{t.title}</h3>
          <p className="text-ink-2">{stageLine(s)}</p>
        </div>
        {inUse ? (
          <span className="text-ink-2">{t.applied}</span>
        ) : (
          <Button size="sm" variant="primary" onClick={() => onChange(applyCvPreferences(value, s))}>
            {t.use}
          </Button>
        )}
      </div>
      <dl className="mt-3 grid gap-2">
        {value.fields && s.fields.length > 0 && (
          <div>
            <dt className="text-ink-2">{t.field}</dt>
            <dd>{s.fields.map((f) => en.careerFields[f]).join(', ')}</dd>
          </div>
        )}
        {s.roles.length > 0 && (
          <div>
            <dt className="text-ink-2">{t.roles}</dt>
            <dd>
              <ul className="grid gap-0.5">
                {s.roles.map((r) => (
                  <li key={r}>
                    <span className="font-medium">{r}</span>
                    {s.evidence[r]?.length ? (
                      <span className="text-ink-2">
                        {' '}
                        {fmt(t.because, { skills: s.evidence[r].slice(0, 4).join(', ') })}
                      </span>
                    ) : null}
                  </li>
                ))}
              </ul>
            </dd>
          </div>
        )}
        {s.levels.length > 0 && (
          <div>
            <dt className="text-ink-2">{t.levels}</dt>
            <dd>{s.levels.map((l) => en.levels[l]).join(', ')}</dd>
          </div>
        )}
        {s.jobTypes.length > 0 && (
          <div>
            <dt className="text-ink-2">{t.jobTypes}</dt>
            <dd>{s.jobTypes.map((j) => en.jobTypes[j]).join(', ')}</dd>
          </div>
        )}
      </dl>
      {inUse && filled.current && <p className="mt-3 text-ink-2">{t.used}</p>}
    </div>
  );
}
