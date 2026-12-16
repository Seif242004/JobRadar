import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useRef, useState, type ReactNode } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { profileApi, type CvHeader, type Preferences, type Profile } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { Button, ButtonLink } from '@/components/ui/Button';
import { Field, Input, Select, Textarea } from '@/components/ui/Field';
import { Icon, type IconName } from '@/components/ui/Icon';
import { Panel } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { DraftList } from '@/features/cv-studio/DraftList';
import { PreferencesForm } from './PreferencesForm';
import { formToPrefs, prefsToForm } from './prefsForm';
import { useProfile } from '@/features/matches/useProfile';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { messageOf } from '@/lib/http/errors';
import { splitList, useDraft } from '@/lib/useDraft';

const t = en.onboarding;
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
        <ol
          className="flex flex-wrap gap-x-6 gap-y-2"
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
                {i < index ? <Icon name="check" size={12} /> : i + 1}
              </span>
              {t.steps[s]}
            </li>
          ))}
        </ol>
      </div>

      {profile.isPending || !profile.data ? (
        <Skeleton className="h-80" />
      ) : step === 'cv' ? (
        <CvStep onNext={() => go('header')} />
      ) : step === 'header' ? (
        <HeaderStep profile={profile.data} onBack={() => go('cv')} onNext={() => go('preferences')} />
      ) : step === 'preferences' ? (
        <PreferencesStep profile={profile.data} onBack={() => go('header')} onNext={() => go('tracks')} />
      ) : step === 'tracks' ? (
        <TracksStep profile={profile.data} onBack={() => go('preferences')} onNext={() => go('done')} />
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

function CvStep({ onNext }: { onNext: () => void }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const navigate = useNavigate();
  const pdfInput = useRef<HTMLInputElement>(null);
  const jsonInput = useRef<HTMLInputElement>(null);
  const [, setHeaderDraft] = useDraft<Partial<CvHeader> | null>('onboarding.header', () => null);

  const upload = useMutation({
    mutationFn: (file: File) => profileApi.importCvPdf(file),
    onSuccess: (result) => {
      queryClient.setQueryData(qk.drafts, { items: result.drafts });
      if (result.header) setHeaderDraft(result.header);
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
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
    onSuccess: (profile) => {
      queryClient.setQueryData(qk.profile, profile);
      void queryClient.invalidateQueries({ queryKey: qk.drafts });
      toast.show(fmt(t.v1Imported, { n: profile.bullets.length }), 'success');
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });

  return (
    <section className="flex flex-col gap-6" aria-labelledby="cv-step">
      <div>
        <h2 id="cv-step" className="text-2xl font-semibold">
          {t.cvTitle}
        </h2>
        <p className="text-ink-2">{t.cvLede}</p>
      </div>
      <Panel className="grid divide-y divide-line md:grid-cols-3 md:divide-x md:divide-y-0">
        <Option
          icon="upload"
          title={t.uploadTitle}
          body={t.uploadBody}
          action={
            <>
              <input
                ref={pdfInput}
                type="file"
                accept="application/pdf"
                className="sr-only"
                tabIndex={-1}
                aria-label={t.uploadAction}
                onChange={(e) => {
                  const file = e.target.files?.[0];
                  if (file) upload.mutate(file);
                  e.target.value = '';
                }}
              />
              <Button variant="primary" loading={upload.isPending} onClick={() => pdfInput.current?.click()}>
                {upload.isPending ? t.uploading : t.uploadAction}
              </Button>
            </>
          }
        />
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
      </Panel>
      <DraftList emptyText={t.noDrafts} />
      <StepNav onNext={onNext} />
    </section>
  );
}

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
  const queryClient = useQueryClient();
  const toast = useToast();
  const [imported] = useDraft<Partial<CvHeader> | null>('onboarding.header', () => null);
  const [form, setForm] = useDraft('onboarding.headerForm', () =>
    headerToForm({ ...imported, ...profile.header }),
  );
  const [error, setError] = useState<string | null>(null);
  const save = useMutation({
    mutationFn: () =>
      profileApi.saveHeader({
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
        education: profile.header?.education ?? [],
        languages: splitList(form.languages),
      }),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: qk.profile, exact: true });
      onNext();
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  const bind = (key: keyof typeof form) => ({
    value: form[key],
    onChange: (e: { target: { value: string } }) => {
      setForm((f) => ({ ...f, [key]: e.target.value }));
      if (key === 'fullName') setError(null);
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
        <Field label={en.auth.email}>
          <Input type="email" autoComplete="email" {...bind('email')} />
        </Field>
        <Field label={t.headline} hint={t.headlineHint} className="sm:col-span-2">
          <Input {...bind('headline')} />
        </Field>
        <Field label={t.phone}>
          <Input type="tel" autoComplete="tel" {...bind('phone')} />
        </Field>
        <Field label={t.location}>
          <Input {...bind('location')} />
        </Field>
        <Field label={t.links} hint={t.linksHint} className="sm:col-span-2">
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
          if (!form.fullName.trim()) {
            setError(en.auth.required);
            return;
          }
          save.mutate();
        }}
      />
    </section>
  );
}

const DEFAULT_PREFS: Preferences = {
  roles: ['Backend Engineer', 'Software Engineer'],
  levels: ['INTERN', 'JUNIOR'],
  cities: ['Cairo', 'Alexandria'],
  remote: ['REMOTE', 'HYBRID', 'ONSITE'],
  jobTypes: ['FULL_TIME', 'INTERNSHIP'],
  maxPostingAgeDays: 21,
  excludeKeywords: ['senior', 'lead'],
  timezone: 'Africa/Cairo',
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
  const [form, setForm] = useDraft('onboarding.prefs', () =>
    prefsToForm(profile.preferences?.roles.length ? profile.preferences : DEFAULT_PREFS),
  );
  const save = useMutation({
    mutationFn: () => profileApi.savePreferences(formToPrefs(form)),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: qk.profile, exact: true });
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
      <PreferencesForm value={form} onChange={setForm} />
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

function TracksStep({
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
      : (profile.preferences?.roles ?? ['Backend Engineer']).slice(0, 2).map((role, i) => ({
          key: `new-${i}`,
          name: role.replace(/ (Engineer|Developer)$/i, ''),
          roles: role,
          keywords: '',
          baseCvId: profile.baseCvs[0]?.id ?? '',
        }));
  const [tracks, setTracks] = useDraft<TrackForm[]>('onboarding.tracks', initial);

  const save = useMutation({
    mutationFn: async () => {
      const activeBulletIds = profile.bullets.filter((b) => !b.archived).map((b) => b.id);
      for (const tr of tracks) {
        let baseCvId = tr.baseCvId || null;
        if (!baseCvId) {
          const cv = await profileApi.createBaseCv({
            name: tr.name,
            bulletIds: activeBulletIds,
            trackId: null,
          });
          baseCvId = cv.id;
        }
        const body = {
          name: tr.name.trim(),
          roles: splitList(tr.roles),
          keywords: splitList(tr.keywords),
          baseCvId,
        };
        if (tr.id) await profileApi.updateTrack({ id: tr.id, ...body });
        else await profileApi.createTrack(body);
      }
      const kept = new Set(tracks.map((tr) => tr.id).filter(Boolean));
      for (const old of profile.tracks) if (!kept.has(old.id)) await profileApi.deleteTrack(old.id);
      await profileApi.completeOnboarding();
    },
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: qk.profile });
      ['onboarding.header', 'onboarding.headerForm', 'onboarding.prefs', 'onboarding.tracks'].forEach((k) => {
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
              <Field label={t.trackRoles} hint={t.rolesHint}>
                <Input value={tr.roles} onChange={(e) => update(tr.key, { roles: e.target.value })} />
              </Field>
              <Field label={t.trackKeywords} hint={en.onboarding.languagesHint}>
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
      <ButtonLink to="/" variant="primary" icon="radar">
        {t.openRadar}
      </ButtonLink>
    </section>
  );
}
