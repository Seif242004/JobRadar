import { chosenFields } from '@/features/onboarding/careerFields';
import { lazy, Suspense, useRef, useState, type ReactNode } from 'react';
import type { Profile } from '@/api/profile';
import { Button } from '@/components/ui/Button';
import { Icon, type IconName } from '@/components/ui/Icon';
import { Panel } from '@/components/ui/Page';
import { useToast } from '@/components/ui/toastContext';
import { resume as resumeText } from '@/i18n/resume';
import { resumeFromProfile } from './fromProfile';
import { emptyResume, isBlank, type Resume } from './model';
import { sampleResume } from './samples';
import { saveOriginal } from './originalFile';
import { resumeFromPdf } from './readPdf';
import { asPdf, CV_FILES } from './word/asPdf';

const PasteCv = lazy(() => import('./PasteCv').then((m) => ({ default: m.PasteCv })));

const t = resumeText;

/** The ways to start a CV: your own file, the template, your profile, or a blank page. */
export function StartCv({
  profile,
  onStart,
  onPdf,
  compact = false,
  quiet = false,
}: {
  profile?: Profile | undefined;
  onStart: (resume: Resume, how: 'pdf' | 'text' | 'sample' | 'profile' | 'blank') => void;
  /** Also gets the file once it was read here, for example to have the server read it too. */
  onPdf?: (file: File) => void;
  compact?: boolean;
  /** The screen says itself that a CV was read. */
  quiet?: boolean;
}) {
  const toast = useToast();
  const input = useRef<HTMLInputElement>(null);
  const [reading, setReading] = useState(false);
  const [pasting, setPasting] = useState(false);
  const field = chosenFields(profile?.preferences.fields)[0];
  const fromProfile = profile ? resumeFromProfile(profile) : null;
  const profileUsable =
    fromProfile !== null &&
    !isBlank(fromProfile) &&
    fromProfile.experience.length + fromProfile.projects.length > 0;

  const read = async (chosen: File) => {
    setReading(true);
    try {
      const file = await asPdf(chosen);
      const resume = await resumeFromPdf(file);
      // The file itself is kept unchanged; what was read from it only feeds matching and the checks.
      await saveOriginal(file);
      onStart(resume, 'pdf');
      if (!quiet) toast.show(t.readDone, 'success');
      onPdf?.(file);
    } catch (e) {
      const known: string[] = [t.readEmpty, t.readArabic, t.readOldWord, t.readWordFailed];
      const why =
        e instanceof Error && e.name === 'PasswordException'
          ? t.readLocked
          : e instanceof Error && known.includes(e.message)
            ? e.message
            : t.readFailed;
      toast.show(why, 'error');
    } finally {
      setReading(false);
    }
  };

  return (
    <section className="flex flex-col gap-4" aria-labelledby="start-cv">
      {!compact && (
        <div>
          <h2 id="start-cv" className="text-xl font-semibold">
            {t.startTitle}
          </h2>
          <p className="text-ink-2">{t.startLede}</p>
        </div>
      )}
      <Panel className="grid divide-y divide-line md:grid-cols-3 md:divide-x md:divide-y-0">
        <Choice
          icon="upload"
          title={t.uploadTitle}
          body={t.uploadBody}
          action={
            <>
              <input
                ref={input}
                type="file"
                accept={CV_FILES}
                className="sr-only"
                tabIndex={-1}
                aria-hidden="true"
                onChange={(e) => {
                  const file = e.target.files?.[0];
                  if (file) void read(file);
                  e.target.value = '';
                }}
              />
              <div className="flex flex-wrap gap-2">
                <Button variant="primary" loading={reading} onClick={() => input.current?.click()}>
                  {reading ? t.reading : t.uploadAction}
                </Button>
                <Button variant="ghost" onClick={() => setPasting(true)}>
                  {t.paste.open}
                </Button>
              </div>
            </>
          }
        />
        <Choice
          icon="file"
          title={t.sampleTitle}
          body={t.sampleBody}
          action={<Button onClick={() => onStart(sampleResume(field), 'sample')}>{t.sampleAction}</Button>}
        />
        <Choice
          icon="list"
          title={t.profileTitle}
          body={profileUsable ? t.profileBody : t.profileEmpty}
          action={
            <div className="flex flex-wrap gap-2">
              {profileUsable && (
                <Button onClick={() => onStart(fromProfile, 'profile')}>{t.profileAction}</Button>
              )}
              <Button variant="ghost" onClick={() => onStart(emptyResume(field), 'blank')}>
                {t.blankAction}
              </Button>
            </div>
          }
        />
      </Panel>
      {pasting && (
        <Suspense fallback={null}>
          <PasteCv
            onClose={() => setPasting(false)}
            onRead={(resume) => {
              setPasting(false);
              onStart(resume, 'text');
            }}
          />
        </Suspense>
      )}
      <p className="flex items-center gap-2 text-sm text-ink-3">
        <Icon name="info" size={16} />
        {t.savedLocallyHint}
      </p>
    </section>
  );
}

function Choice({
  icon,
  title,
  body,
  action,
}: {
  icon: IconName;
  title: string;
  body: string;
  action: ReactNode;
}) {
  return (
    <div className="flex flex-col gap-3 p-5">
      <Icon name={icon} size={22} className="text-accent" />
      <div>
        <h3 className="font-semibold">{title}</h3>
        <p className="text-sm text-ink-2">{body}</p>
      </div>
      <div className="mt-auto pt-1">{action}</div>
    </div>
  );
}
