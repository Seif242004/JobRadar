import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useMemo, useRef, useState, type ReactNode } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { CAREER_FIELDS, type CareerField } from '@/api/common';
import type { User } from '@/api/identity';
import { isActive, profileApi, type CvHeader, type PreferencesInput, type Profile } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { Button, ButtonLink } from '@/components/ui/Button';
import { Field, Input, Select, Textarea, ToggleGroup } from '@/components/ui/Field';
import { Icon, type IconName } from '@/components/ui/Icon';
import { Panel } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { AskForCv } from '@/features/ai/AskForCv';
import { DraftList } from '@/features/cv-studio/DraftList';
import type { Resume } from '@/features/resume/model';
import { StartCv } from '@/features/resume/StartCv';
import { review } from '@/features/resume/coach/review';
import { useResume } from '@/features/resume/storage';
import { headerFromResume } from '@/features/resume/toProfile';
import { useSaveToBank } from '@/features/resume/useSaveToBank';
import { chosenFields, starterRoles } from './careerFields';
import { useFieldWords } from './useFieldWords';
import { PreferencesForm } from './PreferencesForm';
import { formToPrefs, prefsToForm } from './prefsForm';
import { useProfile } from '@/features/matches/useProfile';
import { en } from '@/i18n/en';
import { resume as resumeText } from '@/i18n/resume';
import { onboarding as onboardingText } from '@/i18n/onboarding';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { ApiError, messageOf } from '@/lib/http/errors';
import { deviceZone } from '@/lib/time';
import { splitList, useDraft } from '@/lib/useDraft';

const t = onboardingText;
const STEPS = ['cv', 'header', 'preferences', 'tracks', 'done'] as const;
type Step = (typeof STEPS)[number];

export function OnboardingPage() {
  const [params, setParams] = useSearchParams();
  const raw = params.get('step');
  const step: Step = (STEPS as readonly string[]).includes(raw ?? '') ? (raw as Step) : 'cv';
  const index = STEPS.indexOf(step);
  const profile = useProfile();
  const go = (next: Step) => {
    setParams({ step: next });
    window.scrollTo({ top: 0 });
  };

  return (
    <div className="mx-auto flex w-full max-w-3xl flex-col gap-8 px-4 py-8 md:px-8">
      <div className="flex flex-col gap-4">
        <h1 className="text-3xl font-semibold">{t.title}</h1>
        {/* On a phone five numbered names took three rows; one line and a bar say the same. */}
        <div className="flex flex-col gap-2 sm:hidden">
          <p className="text-sm text-ink-2">
            {fmt(t.stepLabel, { n: index + 1, total: STEPS.length })}
            <span aria-hidden> · </span>
            <span className="font-semibold text-ink">{t.steps[step]}</span>
          </p>
          <div aria-hidden className="grid grid-cols-5 gap-1">
            {STEPS.map((s, i) => (
              <span key={s} className={cn('h-1 rounded-full', i <= index ? 'bg-accent' : 'bg-line-strong')} />
            ))}
          </div>
        </div>
        <ol
          className="flex flex-wrap gap-x-6 gap-y-2 max-sm:hidden"
          aria-label={fmt(t.stepLabel, { n: index + 1, total: STEPS.length })}
        >
          {STEPS.map((s, i) => (
            <li
              key={s}
              aria-current={s === step ? 'step' : undefined}
              className={cn(
                'flex items-center gap-2 text-sm',
                s === step ? 'font-semibold text-ink' : i < index ? 'text-ink-2' : 'text-ink-3',
              )}
            >
              <span
                aria-hidden
                className={cn(
                  'grid size-6 place-items-center rounded-full border text-xs tabular',
                  i < index
                    ? 'border-accent bg-accent text-accent-ink'
                    : s === step
                      ? 'border-accent text-ink'
                      : 'border-line-strong',
                )}
              >
                {i < index ? <Icon name="check" size={12} /> : <span className="glyph-center">{i + 1}</span>}
              </span>
              {t.steps[s]}
            </li>
          ))}
        </ol>
      </div>

      {profile.isPending || !profile.data ? (
        <Skeleton className="h-80" />
      ) : step === 'cv' ? (
        <CvStep profile={profile.data} onNext={() => go('header')} />
      ) : step === 'header' ? (
        <HeaderStep profile={profile.data} onBack={() => go('cv')} onNext={() => go('preferences')} />
      ) : step === 'preferences' ? (
        <PreferencesStep profile={profile.data} onBack={() => go('header')} onNext={() => go('tracks')} />
      ) : step === 'tracks' ? (
        <TracksStep
          profile={profile.data}
          onGo={go}
          onBack={() => go('preferences')}
          onNext={() => go('done')}
        />
      ) : (
        <DoneStep />
      )}
    </div>
  );
}

function StepNav({
  onBack,
  onNext,
  nextLabel,
  busy,
  disabled,
}: {
  onBack?: () => void;
  onNext: () => void;
  nextLabel?: string;
  busy?: boolean;
  disabled?: boolean;
}) {
  return (
    <div className="flex items-center justify-between gap-3 border-t border-line pt-5">
      {onBack ? (
        <Button variant="ghost" icon="chevronLeft" onClick={onBack}>
          {en.app.back}
        </Button>
      ) : (
        <span />
      )}
      <Button variant="primary" onClick={onNext} loading={busy} disabled={disabled}>
        {nextLabel ?? en.app.next}
      </Button>
    </div>
  );
}

function Option({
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
      <Icon name={icon} size={22} className="text-accent-strong" />
      <h3 className="font-sans text-base font-semibold tracking-normal">{title}</h3>
      <p className="flex-1 text-sm text-ink-2">{body}</p>
      {action}
    </div>
  );
}

/** Asked first, because the hints, the sample CV and the starter roles after it follow the answer. */
function FieldQuestion({ profile }: { profile: Profile }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const prefs = profile.preferences;
  // An account that has saved neither starts on the server's default, which is not an answer.
  const [picked, setPicked] = useDraft<CareerField[]>('onboarding.fields', () =>
    prefs.roles.length > 0 ? chosenFields(prefs.fields) : [],
  );
  const save = useMutation({
    mutationFn: profileApi.saveFields,
    onSuccess: (saved) => {
      queryClient.setQueryData<Profile>(qk.profile, (p) => p && { ...p, preferences: saved });
      sessionStorage.removeItem('jobradar.draft.onboarding.prefs');
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  return (
    <div className="grid gap-1.5">
      <ToggleGroup
        label={t.fieldQuestion}
        options={CAREER_FIELDS}
        value={picked}
        onChange={(next) => {
          if (next.length === 0) return; // one field always stays picked
          setPicked(next);
          save.mutate(next);
        }}
        labelOf={(f) => en.careerFields[f]}
      />
      <p className="text-sm text-ink-3">{t.fieldQuestionHint}</p>
    </div>
  );
}

function CvStep({ profile, onNext }: { profile: Profile; onNext: () => void }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const navigate = useNavigate();
  const jsonInput = useRef<HTMLInputElement>(null);
  const [, setHeaderDraft] = useDraft<Partial<CvHeader> | null>('onboarding.header', () => null);
  const [resume, setResume] = useResume();
  const [replacing, setReplacing] = useState(false);
  const bank = useSaveToBank(resume, profile, { quiet: true });
  const score = useMemo(() => (resume ? review(resume).score : 0), [resume]);
  const unused = resume && !replacing && !bank.blocked ? bank.pending : 0;

  const importV1 = useMutation({
    mutationFn: async (file: File) => {
      let json: unknown;
      try {
        json = JSON.parse(await file.text());
      } catch {
        throw new Error(t.v1Invalid);
      }
      return profileApi.importV1Json(json);
    },
    onSuccess: (result) => {
      void queryClient.invalidateQueries({ queryKey: qk.profile, exact: true });
      void queryClient.invalidateQueries({ queryKey: qk.drafts });
      toast.show(fmt(t.v1Imported, { n: result.bulletsCreated + result.draftsCreated }), 'success');
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });

  const start = (next: Resume) => {
    setResume(next);
    setHeaderDraft(headerFromResume(next));
    setReplacing(false);
  };

  return (
    <section className="flex flex-col gap-6" aria-labelledby="cv-step">
      {profile.preferences.fields && <FieldQuestion profile={profile} />}
      <div>
        <h2 id="cv-step" className="text-2xl font-semibold">
          {t.cvTitle}
        </h2>
        <p className="text-ink-2">{t.cvLede}</p>
      </div>

      {!resume || replacing ? (
        <StartCv compact profile={profile} onStart={start} />
      ) : (
        <Panel className="flex flex-col gap-4 p-5">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <h3 className="font-semibold">{t.cvReady}</h3>
              <p className="text-sm text-ink-2">
                {fmt(t.cvSummary, {
                  name: resume.name.trim() || t.cvUnnamed,
                  jobs: resume.experience.length,
                  projects: resume.projects.length,
                })}
              </p>
              <p className="text-sm text-ink-2">{fmt(t.cvScore, { score })}</p>
            </div>
            <div className="flex flex-wrap gap-2">
              <Button variant="ghost" size="sm" onClick={() => setReplacing(true)}>
                {resumeText.replace}
              </Button>
              <ButtonLink size="sm" icon="pen" to="/cv?tab=resume">
                {t.cvEdit}
              </ButtonLink>
            </div>
          </div>
          <div className="flex flex-col gap-2 border-t border-line pt-4">
            <p className="text-sm text-ink-2">
              {bank.blocked ? resumeText.bank.template : resumeText.bank.hint}
            </p>
            <div>
              <Button
                variant="primary"
                icon="radar"
                loading={bank.save.isPending}
                disabled={bank.blocked || bank.pending === 0}
                onClick={() => bank.save.mutate()}
              >
                {bank.pending === 0
                  ? resumeText.bank.upToDate
                  : fmt(bank.pending === 1 ? resumeText.bank.actionOne : resumeText.bank.actionCount, {
                      n: bank.pending,
                    })}
              </Button>
            </div>
          </div>
        </Panel>
      )}

      <details className="group rounded-lg border border-line bg-surface">
        <summary className="flex cursor-pointer list-none items-center gap-2 px-5 py-3 font-medium">
          <Icon
            name="chevronRight"
            size={16}
            className="text-ink-3 transition-transform group-open:rotate-90"
          />
          {t.otherWays}
        </summary>
        <div className="grid divide-y divide-line border-t border-line md:grid-cols-2 md:divide-x md:divide-y-0">
          <Option
            icon="chat"
            title={t.copilotTitle}
            body={t.copilotBody}
            action={
              <Button onClick={() => void navigate('/copilot?mode=cv-builder')}>{t.copilotAction}</Button>
            }
          />
          <Option
            icon="file"
            title={t.v1Title}
            body={t.v1Body}
            action={
              <>
                <input
                  ref={jsonInput}
                  type="file"
                  accept="application/json,.json"
                  className="sr-only"
                  tabIndex={-1}
                  aria-label={t.v1Action}
                  onChange={(e) => {
                    const file = e.target.files?.[0];
                    if (file) importV1.mutate(file);
                    e.target.value = '';
                  }}
                />
                <Button loading={importV1.isPending} onClick={() => jsonInput.current?.click()}>
                  {t.v1Action}
                </Button>
              </>
            }
          />
        </div>
      </details>
      <DraftList emptyText={resume ? undefined : t.noDrafts} />
      {/* The radar cannot start without these lines, and pressing only Next used to say so three steps later. */}
      <StepNav
        nextLabel={unused > 0 ? fmt(t.useLines, { n: unused }) : undefined}
        busy={bank.save.isPending}
        onNext={() => {
          if (unused > 0) bank.save.mutate(undefined, { onSuccess: onNext });
          else onNext();
        }}
      />
    </section>
  );
}

/** Without the empty values, so that they do not hide what another place knows. */
const given = (header: Partial<CvHeader> | null): Partial<CvHeader> =>
  Object.fromEntries(Object.entries(header ?? {}).filter(([, v]) => v !== null && v !== ''));

function headerToForm(h: Partial<CvHeader> | null | undefined) {
  return {
    fullName: h?.fullName ?? '',
    headline: h?.headline ?? '',
    email: h?.email ?? '',
    phone: h?.phone ?? '',
    location: h?.location ?? 'Cairo, Egypt',
    links: (h?.links ?? []).map((l) => `${l.label} | ${l.url}`).join('\n'),
    languages: (h?.languages ?? []).join(', '),
  };
}

function HeaderStep({
  profile,
  onBack,
  onNext,
}: {
  profile: Profile;
  onBack: () => void;
  onNext: () => void;
}) {
  const words = useFieldWords();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [imported] = useDraft<Partial<CvHeader> | null>('onboarding.header', () => null);
  const me = queryClient.getQueryData<User>(qk.me);
  // What signing up already asked for is not asked again.
  const [form, setForm] = useDraft('onboarding.headerForm', () =>
    headerToForm({
      fullName: me?.displayName,
      email: me?.email,
      ...given(imported),
      ...given(profile.header),
    }),
  );
  const [error, setError] = useState<string | null>(null);
  const [emailError, setEmailError] = useState<string | null>(null);
  const save = useMutation({
    mutationFn: () =>
      profileApi.saveHeader({
        ...profile.header,
        // Not asked for here, but the CV has it: what someone studied, and until when, goes on tailored CVs.
        education: profile.header.education.length ? profile.header.education : (imported?.education ?? []),
        fullName: form.fullName.trim(),
        headline: form.headline.trim() || null,
        email: form.email.trim() || null,
        phone: form.phone.trim() || null,
        location: form.location.trim() || null,
        links: form.links
          .split('\n')
          .map((line) => line.split('|').map((s) => s.trim()))
          .filter(
            (parts): parts is [string, string] =>
              parts.length === 2 && Boolean(parts[0]) && Boolean(parts[1]),
          )
          .map(([label, url]) => ({ label, url })),
        languages: splitList(form.languages),
      }),
    onSuccess: (header) => {
      queryClient.setQueryData<Profile>(qk.profile, (p) => p && { ...p, header });
      onNext();
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  const bind = (key: keyof typeof form) => ({
    value: form[key],
    onChange: (e: { target: { value: string } }) => {
      setForm((f) => ({ ...f, [key]: e.target.value }));
      if (key === 'fullName') setError(null);
      if (key === 'email') setEmailError(null);
    },
  });

  return (
    <section className="flex flex-col gap-6" aria-labelledby="header-step">
      <div>
        <h2 id="header-step" className="text-2xl font-semibold">
          {t.headerTitle}
        </h2>
        <p className="text-ink-2">{t.headerLede}</p>
      </div>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label={t.fullName} error={error}>
          <Input
            autoComplete="name"
            {...bind('fullName')}
            onBlur={() => setError(form.fullName.trim() ? null : en.auth.required)}
          />
        </Field>
        <Field label={en.auth.email} error={emailError}>
          <Input
            type="email"
            autoComplete="email"
            {...bind('email')}
            onBlur={() => setEmailError(emailProblem(form.email))}
          />
        </Field>
        <Field label={t.headline} hint={words.headlineHint} className="sm:col-span-2">
          <Input {...bind('headline')} />
        </Field>
        <Field label={t.phone}>
          <Input type="tel" autoComplete="tel" {...bind('phone')} />
        </Field>
        <Field label={t.location}>
          <Input {...bind('location')} />
        </Field>
        <Field label={t.links} hint={words.linksHint} className="sm:col-span-2">
          <Textarea rows={3} {...bind('links')} />
        </Field>
        <Field label={t.languages} hint={t.languagesHint} className="sm:col-span-2">
          <Input {...bind('languages')} />
        </Field>
      </div>
      <StepNav
        onBack={onBack}
        busy={save.isPending}
        onNext={() => {
          const nameError = form.fullName.trim() ? null : en.auth.required;
          const mailError = emailProblem(form.email);
          setError(nameError);
          setEmailError(mailError);
          if (nameError || mailError) {
            requestAnimationFrame(() => {
              document.querySelector<HTMLElement>('main [aria-invalid="true"]')?.focus();
            });
            return;
          }
          save.mutate();
        }}
      />
    </section>
  );
}

/** The CV header needs an email: it is on every CV and onboarding cannot finish without it. */
function emailProblem(email: string): string | null {
  const v = email.trim();
  if (!v) return en.auth.required;
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(v) ? null : en.auth.invalidEmail;
}

const DEFAULT_PREFS: PreferencesInput = {
  roles: [],
  levels: ['INTERN', 'JUNIOR'],
  cities: ['Cairo', 'Alexandria'],
  remote: ['REMOTE', 'HYBRID', 'ONSITE'],
  jobTypes: ['FULL_TIME', 'INTERNSHIP', 'WORKING_STUDENT'],
  maxPostingAgeDays: 21,
  excludeKeywords: ['senior', 'lead'],
  timezone: deviceZone(),
  dailyApplicationCap: 10,
};

function PreferencesStep({
  profile,
  onBack,
  onNext,
}: {
  profile: Profile;
  onBack: () => void;
  onNext: () => void;
}) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const starters = starterRoles(chosenFields(profile.preferences.fields));
  const [form, setForm] = useDraft('onboarding.prefs', () =>
    prefsToForm(
      profile.preferences.roles.length
        ? profile.preferences
        : {
            ...DEFAULT_PREFS,
            roles: starters,
            fields: profile.preferences.fields && chosenFields(profile.preferences.fields),
          },
    ),
  );
  const save = useMutation({
    mutationFn: () => profileApi.savePreferences(formToPrefs(form)),
    onSuccess: (preferences) => {
      // The next step starts from these roles, so they must be here before it opens.
      queryClient.setQueryData<Profile>(qk.profile, (p) => p && { ...p, preferences });
      onNext();
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  return (
    <section className="flex flex-col gap-6" aria-labelledby="prefs-step">
      <div>
        <h2 id="prefs-step" className="text-2xl font-semibold">
          {t.prefsTitle}
        </h2>
        <p className="text-ink-2">{t.prefsLede}</p>
      </div>
      <PreferencesForm
        value={form}
        onChange={setForm}
        // A fresh account still showing the starter values gets the CV's suggestions filled in.
        autoFillFromCv={!profile.preferences.roles.length && form.rolesText === starters.join(', ')}
      />
      <StepNav
        onBack={onBack}
        busy={save.isPending}
        onNext={() => save.mutate()}
        disabled={splitList(form.rolesText).length === 0}
      />
    </section>
  );
}

interface TrackForm {
  id?: string;
  key: string;
  name: string;
  roles: string;
  keywords: string;
  baseCvId: string; // '' = create one from confirmed bullets
}

/** Where each thing the server can find missing is filled in. */
const MISSING_AT: Record<string, Step> = { bullets: 'cv', header: 'header', preferences: 'preferences' };

function TracksStep({
  profile,
  onGo,
  onBack,
  onNext,
}: {
  profile: Profile;
  onGo: (step: Step) => void;
  onBack: () => void;
  onNext: () => void;
}) {
  const words = useFieldWords();
  const queryClient = useQueryClient();
  const toast = useToast();
  const examples = starterRoles(chosenFields(profile.preferences.fields).slice(0, 1));
  const initial = (): TrackForm[] =>
    profile.tracks.length > 0
      ? profile.tracks.map((tr) => ({
          id: tr.id,
          key: tr.id,
          name: tr.name,
          roles: tr.roles.join(', '),
          keywords: tr.keywords.join(', '),
          baseCvId: tr.baseCvId ?? '',
        }))
      : (profile.preferences.roles.length ? profile.preferences.roles : examples.slice(0, 1))
          .slice(0, 2)
          .map((role, i) => ({
            key: `new-${i}`,
            name: role.replace(/ (Engineer|Developer)$/i, ''),
            roles: role,
            keywords: '',
            baseCvId: profile.baseCvs[0]?.id ?? '',
          }));
  const [tracks, setTracks] = useDraft<TrackForm[]>('onboarding.tracks', initial);
  const [missing, setMissing] = useState<{ text: string; at?: Step }[]>([]);

  const save = useMutation({
    mutationFn: async () => {
      setMissing([]);
      const activeBulletIds = profile.bullets.filter(isActive).map((b) => b.id);
      for (const tr of tracks) {
        let baseCvId = tr.baseCvId || null;
        if (!baseCvId) {
          const cv = await profileApi.createBaseCv({ name: tr.name.trim(), bulletIds: activeBulletIds });
          baseCvId = cv.id;
        }
        const body = {
          name: tr.name.trim(),
          roles: splitList(tr.roles),
          keywords: splitList(tr.keywords),
          baseCvId,
          active: true,
        };
        const saved = tr.id
          ? await profileApi.updateTrack({ id: tr.id, ...body })
          : await profileApi.createTrack(body);
        // Remember what was created, so a retry after a refusal does not create it twice.
        setTracks((list) =>
          list.map((x) => (x.key === tr.key ? { ...x, id: saved.id, baseCvId: saved.baseCvId ?? '' } : x)),
        );
      }
      const kept = new Set(tracks.map((tr) => tr.id).filter(Boolean));
      for (const old of profile.tracks) if (!kept.has(old.id)) await profileApi.deleteTrack(old.id);
      try {
        await profileApi.completeOnboarding();
      } catch (error) {
        if (error instanceof ApiError && error.code === 'onboarding-incomplete') {
          const status = await profileApi.onboarding();
          setMissing(
            status.missing.map((step) => ({
              text:
                step === 'bullets'
                  ? fmt(t.missingBullets, { have: status.activeBullets, need: status.requiredBullets })
                  : ((t.missingSteps as Record<string, string>)[step] ?? step),
              at: MISSING_AT[step],
            })),
          );
          await queryClient.invalidateQueries({ queryKey: qk.profile });
          return false;
        }
        throw error;
      }
      return true;
    },
    onSuccess: async (completed) => {
      if (!completed) return;
      await queryClient.invalidateQueries({ queryKey: qk.profile });
      [
        'onboarding.header',
        'onboarding.headerForm',
        'onboarding.fields',
        'onboarding.prefs',
        'onboarding.tracks',
      ].forEach((k) => {
        sessionStorage.removeItem(`jobradar.draft.${k}`);
      });
      onNext();
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });

  const update = (key: string, patch: Partial<TrackForm>) => {
    setTracks((list) => list.map((tr) => (tr.key === key ? { ...tr, ...patch } : tr)));
  };
  const valid = tracks.length > 0 && tracks.every((tr) => tr.name.trim());

  return (
    <section className="flex flex-col gap-6" aria-labelledby="tracks-step">
      <div>
        <h2 id="tracks-step" className="text-2xl font-semibold">
          {t.tracksTitle}
        </h2>
        <p className="text-ink-2">{t.tracksLede}</p>
      </div>
      <ul className="flex flex-col gap-4">
        {tracks.map((tr) => (
          <li key={tr.key}>
            <Panel as="div" className="grid gap-4 p-5 sm:grid-cols-2">
              <Field label={t.trackName}>
                <Input value={tr.name} onChange={(e) => update(tr.key, { name: e.target.value })} />
              </Field>
              <Field label={t.trackBaseCv}>
                <Select value={tr.baseCvId} onChange={(e) => update(tr.key, { baseCvId: e.target.value })}>
                  <option value="">{t.trackBaseCvNew}</option>
                  {profile.baseCvs.map((cv) => (
                    <option key={cv.id} value={cv.id}>
                      {cv.name}
                    </option>
                  ))}
                </Select>
              </Field>
              <Field label={t.trackRoles} hint={fmt(t.rolesHint, { examples: examples.join(', ') })}>
                <Input value={tr.roles} onChange={(e) => update(tr.key, { roles: e.target.value })} />
              </Field>
              <Field
                label={t.trackKeywords}
                hint={fmt(t.trackKeywordsHint, { examples: words.skillsExample })}
              >
                <Input value={tr.keywords} onChange={(e) => update(tr.key, { keywords: e.target.value })} />
              </Field>
              {tracks.length > 1 && (
                <div className="sm:col-span-2">
                  <Button
                    size="sm"
                    variant="ghost"
                    icon="trash"
                    onClick={() => setTracks((list) => list.filter((x) => x.key !== tr.key))}
                  >
                    {t.removeTrack}
                  </Button>
                </div>
              )}
            </Panel>
          </li>
        ))}
      </ul>
      <div>
        <Button
          icon="plus"
          onClick={() =>
            setTracks((list) => [
              ...list,
              {
                key: `new-${Date.now()}`,
                name: '',
                roles: '',
                keywords: '',
                baseCvId: profile.baseCvs[0]?.id ?? '',
              },
            ])
          }
        >
          {t.addTrack}
        </Button>
      </div>
      {!valid && <p className="text-sm text-ink-3">{t.trackNeeded}</p>}
      {missing.length > 0 && (
        <div role="alert" className="rounded-md border border-warm bg-raised p-4 text-sm">
          <p className="font-medium text-ink">{t.incompleteTitle}</p>
          <ul className="mt-2 list-disc pl-5 text-ink-2">
            {missing.map((m) => (
              <li key={m.text}>
                {m.text}{' '}
                {m.at && (
                  <button
                    type="button"
                    className="min-h-6 font-medium text-accent-strong underline underline-offset-2"
                    onClick={() => onGo(m.at ?? 'cv')}
                  >
                    {fmt(t.missingGo, { step: t.steps[m.at] })}
                  </button>
                )}
              </li>
            ))}
          </ul>
        </div>
      )}
      <StepNav
        onBack={onBack}
        onNext={() => save.mutate()}
        nextLabel={t.finish}
        busy={save.isPending}
        disabled={!valid}
      />
    </section>
  );
}

function DoneStep() {
  return (
    <section className="flex flex-col items-start gap-4" aria-labelledby="done-step">
      <h2 id="done-step" className="text-2xl font-semibold">
        {t.doneTitle}
      </h2>
      <p className="max-w-prose text-ink-2">{t.doneBody}</p>
      <AskForCv />
      <ButtonLink to="/" variant="primary" icon="radar">
        {t.openRadar}
      </ButtonLink>
    </section>
  );
}
