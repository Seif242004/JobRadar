import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useMemo, useState, type ReactNode } from 'react';
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router';
import { applicationsApi } from '@/api/applications';
import { labelOf } from '@/api/common';
import { identityApi } from '@/api/identity';
import { ingestionApi, type Source } from '@/api/ingestion';
import { llmApi } from '@/api/llm';
import {
  CHANNEL_KINDS,
  TYPED_CHANNEL_KINDS,
  notificationsApi,
  type Channel,
  type NotificationPrefs,
} from '@/api/notifications';
import { profileApi } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { BarChart } from '@/components/ui/BarChart';
import { Button, IconButton } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Field, Input, PasswordInput, Select, Switch } from '@/components/ui/Field';
import { Icon } from '@/components/ui/Icon';
import { Page, Panel } from '@/components/ui/Page';
import { SaveBar } from '@/components/ui/SaveBar';
import { applicationsCsv, collectMyData, saveFile } from './exportData';
import { Skeleton } from '@/components/ui/Skeleton';
import { Tabs } from '@/components/ui/Tabs';
import { useToast } from '@/components/ui/toastContext';
import { useProfile } from '@/features/matches/useProfile';
import { emailsIn, formatSchedule, plainSourceName, sourceName } from '@/features/settings/sources';
import { withScheme } from '@/features/share/sharedLink';
import { PreferencesForm } from '@/features/onboarding/PreferencesForm';
import { formToPrefs, prefsToForm, type PreferencesFormValue } from '@/features/onboarding/prefsForm';
import { en } from '@/i18n/en';
import { settings as settingsText } from '@/i18n/settings';
import { onboarding as onboardingText } from '@/i18n/onboarding';
import { share as shareText } from '@/i18n/share';
import { fmt } from '@/i18n/fmt';
import { ApiError, messageOf, newToServer } from '@/lib/http/errors';
import { setThemeChoice, useThemeChoice, type ThemeChoice } from '@/lib/theme';
import { deviceZone, formatAgeSince, formatDate, formatDateTime } from '@/lib/time';
import { useInstall } from '@/lib/install';
import { clearDrafts } from '@/lib/useDraft';
import { putBack, useUndoable } from '@/lib/useUndoable';
import { pushBlocker, subscribeToPush } from '@/lib/webPush';

const t = settingsText;

function Section({
  id,
  title,
  lede,
  children,
}: {
  id: string;
  title: string;
  lede?: ReactNode;
  children: ReactNode;
}) {
  return (
    <Panel aria-labelledby={`${id}-title`} id={id} className="scroll-mt-32 lg:scroll-mt-20 p-5 md:p-6">
      <h2 id={`${id}-title`} className="text-xl font-semibold">
        {title}
      </h2>
      {lede && <p className="mt-1 max-w-prose text-ink-2">{lede}</p>}
      <div className="mt-5">{children}</div>
    </Panel>
  );
}

type SettingsTab = 'profile' | 'search' | 'notifications' | 'connections' | 'privacy';
const TABS: SettingsTab[] = ['profile', 'search', 'notifications', 'connections', 'privacy'];

/** The tab each section is on, so a link such as /settings#gmail opens the section it names. */
const TAB_OF_SECTION: Record<string, SettingsTab> = {
  account: 'profile',
  password: 'profile',
  appearance: 'profile',
  preferences: 'search',
  sources: 'search',
  channels: 'notifications',
  alerts: 'notifications',
  gmail: 'connections',
  usage: 'privacy',
  export: 'privacy',
  danger: 'privacy',
};

/**
 * Settings a person needs, one group at a time: profile, what to look for, how to be told,
 * connected accounts, and privacy. Operator controls (source health, pause switches) live on
 * the admin-only Source status page instead.
 */
export function SettingsPage() {
  const [params, setParams] = useSearchParams();
  const raw = params.get('tab');
  const section = useLocation().hash.slice(1);
  // Google's answer to "Connect Gmail" comes back as ?gmail=..., and its message belongs to that section.
  const linked = TAB_OF_SECTION[section] ?? (params.has('gmail') ? 'connections' : undefined);
  const tab: SettingsTab = TABS.includes(raw as SettingsTab) ? (raw as SettingsTab) : (linked ?? 'profile');
  useEffect(() => {
    if (!section || !TAB_OF_SECTION[section]) return;
    document.getElementById(section)?.scrollIntoView({ block: 'start' });
  }, [section, tab]);
  const me = useQuery({ queryKey: qk.me, queryFn: ({ signal }) => identityApi.me(signal) });
  const isAdmin = me.data?.roles.includes('ADMIN') ?? false;
  return (
    <Page title={t.title} lede={t.lede}>
      <Tabs
        tabs={TABS.map((id) => ({ id, label: t.tabs[id] }))}
        value={tab}
        onChange={(id) =>
          setParams(id === 'profile' ? {} : { tab: id }, { replace: true, preventScrollReset: true })
        }
        label={t.title}
        idPrefix="settings"
      />
      <div
        id="settings-panel"
        role="tabpanel"
        aria-labelledby={`settings-tab-${tab}`}
        className="flex flex-col gap-6"
      >
        {tab === 'profile' && (
          <>
            <AccountSection />
            <PasswordSection />
            <AppearanceSection />
            <AppSection />
          </>
        )}
        {tab === 'search' && (
          <>
            <PreferencesSection />
            <FollowCompaniesSection />
          </>
        )}
        {tab === 'notifications' && (
          <>
            <ChannelsSection />
            <AlertsSection />
          </>
        )}
        {tab === 'connections' && <GmailSection />}
        {tab === 'privacy' && (
          <>
            <UsageSection isAdmin={isAdmin} />
            <ExportSection />
            <DeleteSection />
          </>
        )}
      </div>
      {isAdmin && (
        <p className="text-sm text-ink-3">
          {t.adminHint}{' '}
          <Link to="/admin/sources" className="font-medium text-accent-strong hover:underline">
            {t.adminLink}
          </Link>
          {' · '}
          <Link to="/admin/invites" className="font-medium text-accent-strong hover:underline">
            {t.invitesLink}
          </Link>
        </p>
      )}
    </Page>
  );
}

/** Where the user's jobs come from, in plain words, and a form to follow another company. */
function FollowCompaniesSection() {
  const sources = useQuery({ queryKey: qk.sources, queryFn: ({ signal }) => ingestionApi.sources(signal) });
  const list = useMemo(
    () =>
      [...(sources.data ?? [])]
        .filter((s) => s.enabled)
        .sort((a, b) =>
          plainSourceName(a.key, a.companyName).localeCompare(plainSourceName(b.key, b.companyName)),
        ),
    [sources.data],
  );
  return (
    <Section id="sources" title={t.sections.follow} lede={t.followLede}>
      <TrackCompanyForm />
      {/* Dozens of names nobody edits: one line says how many, a tap lists them. */}
      <details className="group mt-6">
        <summary className="flex min-h-11 cursor-pointer list-none items-center gap-2 font-semibold [&::-webkit-details-marker]:hidden">
          <Icon name="chevronRight" size={16} className="transition-transform group-open:rotate-90" />
          {list.length > 0 ? fmt(t.followingCount, { n: list.length }) : t.followingTitle}
        </summary>
        {sources.isPending ? (
          <Skeleton className="h-24" />
        ) : sources.isError ? (
          <ErrorState error={sources.error} onRetry={() => void sources.refetch()} />
        ) : list.length === 0 ? (
          <EmptyState body={t.sourcesEmpty} />
        ) : (
          <ul className="grid gap-x-6 sm:grid-cols-2">
            {list.map((s) => (
              <li
                key={s.key}
                className="flex items-center justify-between gap-3 border-b border-line py-2 text-sm"
              >
                <span className="min-w-0 truncate">{plainSourceName(s.key, s.companyName)}</span>
                <span className="shrink-0 text-ink-3">
                  {s.paused || s.health === 'PAUSED'
                    ? t.plainStatus.paused
                    : s.health === 'NEEDS_SETUP' || !s.configured
                      ? t.plainStatus.setup
                      : s.lastRunAt
                        ? fmt(t.plainStatus.checked, { ago: formatAgeSince(s.lastRunAt) })
                        : t.plainStatus.on}
                </span>
              </li>
            ))}
          </ul>
        )}
      </details>
    </Section>
  );
}

type HealthTone = 'good' | 'warn' | 'bad' | 'quiet';
const HEALTH_TONE: Record<string, HealthTone> = {
  OK: 'good',
  PARTIAL: 'warn',
  BACKING_OFF: 'warn',
  BLOCKED_BY_SITE: 'warn',
  NEEDS_SETUP: 'quiet',
  WAITING: 'quiet',
  PAUSED: 'quiet',
  OFF: 'quiet',
  FAILING: 'bad',
};
const TONE_CLASS: Record<HealthTone, string> = {
  good: 'border-success text-success',
  warn: 'border-warm text-warm',
  bad: 'border-danger text-danger',
  quiet: 'border-line-strong text-ink-2',
};
/** Worst first, so a source that needs attention sits at the top of the list. */
const HEALTH_ORDER = [
  'FAILING',
  'BLOCKED_BY_SITE',
  'BACKING_OFF',
  'PARTIAL',
  'NEEDS_SETUP',
  'WAITING',
  'OK',
  'PAUSED',
  'OFF',
];

/** Every source's health with pause switches: the admin-only Source status page. */
export function SourceStatusSection() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const me = useQuery({ queryKey: qk.me, queryFn: ({ signal }) => identityApi.me(signal) });
  const sources = useQuery({ queryKey: qk.sources, queryFn: ({ signal }) => ingestionApi.sources(signal) });
  const isAdmin = me.data?.roles.includes('ADMIN') ?? false;
  const pause = useMutation({
    mutationFn: ({ key, paused }: { key: string; paused: boolean }) => ingestionApi.setPaused(key, paused),
    onMutate: async ({ key, paused }) => {
      // Flip the switch at once; the next GET brings the real health back.
      await queryClient.cancelQueries({ queryKey: qk.sources });
      const before = queryClient.getQueryData<Source[]>(qk.sources);
      queryClient.setQueryData<Source[]>(qk.sources, (list) =>
        list?.map((s) => (s.key === key ? { ...s, paused, health: paused ? 'PAUSED' : s.health } : s)),
      );
      return { before };
    },
    onSuccess: (_, { key, paused }) => {
      const s = queryClient.getQueryData<Source[]>(qk.sources)?.find((x) => x.key === key);
      toast.show(
        fmt(paused ? t.sourcePaused : t.sourceResumed, { name: sourceName(key, s?.companyName) }),
        'success',
      );
    },
    onError: (e, _, ctx) => {
      if (ctx?.before) queryClient.setQueryData(qk.sources, ctx.before);
      toast.show(messageOf(e), 'error');
    },
    onSettled: () => queryClient.invalidateQueries({ queryKey: qk.sources }),
  });
  const sorted = useMemo(
    () =>
      [...(sources.data ?? [])].sort(
        (a, b) =>
          (HEALTH_ORDER.indexOf(a.health) + 1 || 99) - (HEALTH_ORDER.indexOf(b.health) + 1 || 99) ||
          a.key.localeCompare(b.key),
      ),
    [sources.data],
  );
  return (
    <Section id="sources" title={t.sections.sources} lede={t.sourcesLede}>
      {sources.isPending ? (
        <div className="flex flex-col gap-2">
          <Skeleton className="h-14" />
          <Skeleton className="h-14" />
          <Skeleton className="h-14" />
        </div>
      ) : sources.isError ? (
        <ErrorState error={sources.error} onRetry={() => void sources.refetch()} />
      ) : sorted.length === 0 ? (
        <EmptyState body={t.sourcesEmpty} />
      ) : (
        <>
          {!isAdmin && <p className="mb-3 text-sm text-ink-3">{t.sourcesAdminOnly}</p>}
          <ul className="flex flex-col divide-y divide-line">
            {sorted.map((source) => (
              <SourceRow
                key={source.key}
                source={source}
                isAdmin={isAdmin}
                onPause={(paused) => {
                  pause.mutate({ key: source.key, paused });
                }}
              />
            ))}
          </ul>
        </>
      )}
    </Section>
  );
}

function TrackCompanyForm() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [url, setUrl] = useState('');
  const [company, setCompany] = useState('');
  const [error, setError] = useState<string | null>(null);
  // A page with no readable board may still list where to send a CV; the server names them.
  const [emails, setEmails] = useState<string[]>([]);
  const track = useMutation({
    mutationFn: () => ingestionApi.track(withScheme(url.trim()), company.trim() || undefined),
    onSuccess: (source) => {
      const name = sourceName(source.key, source.companyName);
      const isNew = !(queryClient.getQueryData<Source[]>(qk.sources) ?? []).some((s) => s.key === source.key);
      toast.show(fmt(isNew ? t.tracked : t.alreadyTracked, { name }), 'success');
      setUrl('');
      setCompany('');
      void queryClient.invalidateQueries({ queryKey: qk.sources });
    },
    onError: (e) => {
      if (e instanceof ApiError && e.code === 'no-careers-board') {
        setError(t.noBoard);
        setEmails(emailsIn(e.problem.detail));
      } else setError(messageOf(e));
    },
  });
  return (
    <form
      className="mb-6 flex flex-col gap-3 rounded-md border border-line p-4"
      aria-labelledby="track-title"
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        setError(null);
        setEmails([]);
        if (!/^https?:\/\/\S+\.\S+/i.test(withScheme(url.trim()))) {
          setError(shareText.badLink);
          return;
        }
        track.mutate();
      }}
    >
      <h3 id="track-title" className="font-sans text-base font-semibold tracking-normal">
        {t.trackTitle}
      </h3>
      <p className="max-w-prose text-sm text-ink-2">{t.trackLede}</p>
      <div className="grid gap-3 sm:grid-cols-[2fr_1fr]">
        <Field label={t.trackUrl} error={error ?? undefined}>
          <Input
            type="text"
            inputMode="url"
            autoCapitalize="none"
            spellCheck={false}
            placeholder="https://"
            value={url}
            onChange={(e) => {
              setUrl(e.target.value);
              setError(null);
            }}
          />
        </Field>
        <Field label={t.trackCompany}>
          <Input value={company} autoComplete="organization" onChange={(e) => setCompany(e.target.value)} />
        </Field>
      </div>
      {emails.length > 0 && <ContactList label={t.noBoardEmails} emails={emails} />}
      <div>
        <Button type="submit" icon="plus" loading={track.isPending}>
          {track.isPending ? t.tracking : t.track}
        </Button>
      </div>
    </form>
  );
}

/** Addresses a careers page lists for applicants, each opening the user's own mail app. */
function ContactList({ label, emails }: { label: string; emails: string[] }) {
  return (
    <p className="mt-1 flex flex-wrap gap-x-2 gap-y-1 text-sm text-ink-2">
      <span>{label}</span>
      {emails.map((address) => (
        <a
          key={address}
          href={`mailto:${address}`}
          className="font-medium break-all text-accent-strong hover:underline"
        >
          {address}
        </a>
      ))}
    </p>
  );
}

function SourceRow({
  source,
  isAdmin,
  onPause,
}: {
  source: Source;
  isAdmin: boolean;
  onPause: (paused: boolean) => void;
}) {
  const name = sourceName(source.key, source.companyName);
  const health = source.health;
  const label = (t.sourceHealth as Record<string, string>)[health] ?? health;
  const hint = (t.sourceHealthHint as Record<string, string>)[health];
  const tone = HEALTH_TONE[health] ?? 'quiet';
  const run = source.lastRun;
  const showRetry =
    source.blockedUntil && new Date(source.blockedUntil).getTime() > Date.now() && !source.paused;
  return (
    <li className="flex items-start gap-4 py-3">
      <div className="min-w-0 flex-1">
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
          <span className="font-medium">{name}</span>
          <span
            className={`rounded-full border px-2 py-0.5 text-xs font-medium ${TONE_CLASS[tone]}`}
            title={hint}
          >
            {label}
          </span>
        </div>
        <p className="mt-1 text-sm text-ink-2">
          {run
            ? fmt(t.sourceLastRun, {
                age: formatAgeSince(run.finishedAt ?? run.startedAt),
                fetched: run.fetched,
                created: run.created,
              })
            : t.sourceNeverRun}
          {source.schedule && source.enabled && (
            <span className="text-ink-3">
              {' '}
              · {fmt(t.sourceEvery, { every: formatSchedule(source.schedule) })}
            </span>
          )}
        </p>
        {source.contactEmails.length > 0 && (
          <ContactList label={t.sourceContact} emails={source.contactEmails} />
        )}
        {hint && tone !== 'good' && <p className="mt-0.5 text-sm text-ink-3">{hint}</p>}
        {showRetry && source.blockedUntil && (
          <p className="mt-0.5 text-sm text-ink-3">
            {fmt(t.sourceNextTry, { time: formatDateTime(source.blockedUntil) })}
          </p>
        )}
      </div>
      {source.health !== 'OFF' && (
        <Switch
          checked={!source.paused}
          onChange={(on) => {
            onPause(!on);
          }}
          label={fmt(t.sourcePause, { name })}
          disabled={!isAdmin}
        />
      )}
    </li>
  );
}

function AccountSection() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const me = useQuery({ queryKey: qk.me, queryFn: ({ signal }) => identityApi.me(signal) });
  const [name, setName] = useState<string | null>(null);
  const save = useMutation({
    mutationFn: (displayName: string) => identityApi.updateMe({ displayName }),
    onSuccess: (user) => {
      queryClient.setQueryData(qk.me, user);
      setName(null);
      toast.show(en.app.saved, 'success');
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  return (
    <Section id="account" title={t.sections.account}>
      {me.isPending ? (
        <Skeleton className="h-24" />
      ) : me.isError ? (
        <ErrorState error={me.error} onRetry={() => void me.refetch()} />
      ) : (
        <form
          className="grid gap-4 sm:grid-cols-2"
          onSubmit={(e) => {
            e.preventDefault();
            if (name?.trim()) save.mutate(name.trim());
          }}
        >
          <Field label={t.displayName}>
            <Input
              value={name ?? me.data.displayName ?? ''}
              onChange={(e) => setName(e.target.value)}
              autoComplete="name"
            />
          </Field>
          <Field label={t.email}>
            <Input value={me.data.email} readOnly disabled />
          </Field>
          <div className="sm:col-span-2">
            <Button type="submit" variant="primary" disabled={!name?.trim()} loading={save.isPending}>
              {en.app.save}
            </Button>
          </div>
        </form>
      )}
    </Section>
  );
}

type PasswordField = 'current' | 'next' | 'confirm';
const EMPTY_PASSWORDS: Record<PasswordField, string> = { current: '', next: '', confirm: '' };

/** Checks one field the way the server would, so most mistakes show before anything is sent. */
function passwordError(field: PasswordField, v: Record<PasswordField, string>): string | undefined {
  if (field === 'next' && v.next && v.next.length < 10) return en.auth.shortPassword;
  if (field === 'next' && v.next && v.next === v.current) return t.passwordSame;
  if (field === 'confirm' && v.confirm && v.confirm !== v.next) return t.passwordMismatch;
  return undefined;
}

function PasswordSection() {
  const toast = useToast();
  const [values, setValues] = useState(EMPTY_PASSWORDS);
  const [errors, setErrors] = useState<Partial<Record<PasswordField, string>>>({});
  const change = useMutation({
    mutationFn: () => identityApi.changePassword(values.current, values.next),
    onSuccess: () => {
      setValues(EMPTY_PASSWORDS);
      setErrors({});
      toast.show(t.passwordChanged, 'success');
    },
    onError: (e) => {
      // A wrong current password belongs next to that field; anything else is a toast.
      if (e instanceof ApiError && e.code === 'wrong-password') {
        setErrors({ current: t.wrongPassword });
      } else {
        toast.show(messageOf(e), 'error');
      }
    },
  });
  const others = useMutation({
    mutationFn: () => identityApi.signOutOthers(),
    onSuccess: () => toast.show(t.signedOutOthers, 'success'),
    onError: (e) => toast.show(newToServer(e), 'error'),
  });
  const ready =
    values.current.length > 0 &&
    values.next.length > 0 &&
    values.confirm.length > 0 &&
    !(['next', 'confirm'] as const).some((f) => passwordError(f, values));
  const field = (name: PasswordField, label: string, autoComplete: string) => (
    <Field label={label} error={errors[name]}>
      <PasswordInput
        autoComplete={autoComplete}
        value={values[name]}
        onBlur={() => setErrors((er) => ({ ...er, [name]: passwordError(name, values) }))}
        onChange={(e) => {
          const value = e.target.value;
          setValues((v) => ({ ...v, [name]: value }));
          setErrors((er) => ({ ...er, [name]: undefined }));
        }}
      />
    </Field>
  );
  return (
    <Section id="password" title={t.sections.password} lede={t.passwordLede}>
      <form
        className="grid gap-4 sm:grid-cols-2"
        noValidate
        onSubmit={(e) => {
          e.preventDefault();
          if (ready) change.mutate();
        }}
      >
        <div className="sm:col-span-2 sm:max-w-[calc(50%-0.5rem)]">
          {field('current', t.currentPassword, 'current-password')}
        </div>
        {field('next', t.newPassword, 'new-password')}
        {field('confirm', t.confirmPassword, 'new-password')}
        <div className="sm:col-span-2">
          <Button type="submit" variant="primary" disabled={!ready} loading={change.isPending}>
            {t.changePassword}
          </Button>
        </div>
      </form>
      <div className="mt-6 flex flex-wrap items-center justify-between gap-3 border-t border-line pt-4">
        <p className="max-w-prose min-w-0 flex-1 basis-64 text-sm text-ink-2">{t.signOutOthersLede}</p>
        <Button loading={others.isPending} onClick={() => others.mutate()}>
          {t.signOutOthers}
        </Button>
      </div>
    </Section>
  );
}

function PreferencesSection() {
  const profile = useProfile();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [form, setForm] = useState<PreferencesFormValue | null>(null);
  const current = form ?? (profile.data?.preferences ? prefsToForm(profile.data.preferences) : null);
  const save = useMutation({
    mutationFn: (value: PreferencesFormValue) => profileApi.savePreferences(formToPrefs(value)),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: qk.profile, exact: true });
      void queryClient.invalidateQueries({ queryKey: qk.matches.all });
      setForm(null);
      toast.show(en.app.saved, 'success');
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  return (
    <Section id="preferences" title={t.sections.preferences} lede={onboardingText.prefsSettingsLede}>
      {!current ? (
        <Skeleton className="h-64" />
      ) : (
        <form
          className="flex flex-col gap-5"
          onSubmit={(e) => {
            e.preventDefault();
            save.mutate(current);
          }}
        >
          <PreferencesForm value={current} onChange={setForm} />
          <SaveBar dirty={form !== null} saving={save.isPending} onDiscard={() => setForm(null)} />
        </form>
      )}
    </Section>
  );
}

function GmailSection() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [params, setParams] = useSearchParams();
  const gmail = useQuery({ queryKey: qk.gmail, queryFn: ({ signal }) => applicationsApi.gmail(signal) });
  // Google sends the browser back to /settings?gmail=linked or ?gmail=error&reason=...
  const outcome = params.get('gmail');
  const reason = params.get('reason');
  const [callbackError, setCallbackError] = useState<string | null>(null);
  useEffect(() => {
    if (!outcome) return;
    if (outcome === 'linked') {
      toast.show(t.gmailLinked, 'success');
      void queryClient.invalidateQueries({ queryKey: qk.gmail });
    } else {
      setCallbackError(labelOf(t.gmailErrors, reason ?? 'exchange-failed'));
    }
    const next = new URLSearchParams(params);
    next.set('tab', 'connections');
    next.delete('gmail');
    next.delete('reason');
    setParams(next, { replace: true, preventScrollReset: true });
  }, [outcome, reason, params, setParams, toast, queryClient]);

  const connect = useMutation({
    mutationFn: () => applicationsApi.gmailConnect(),
    onSuccess: ({ url }) => {
      window.location.assign(url);
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  const disconnect = useMutation({
    mutationFn: () => applicationsApi.gmailDisconnect(),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: qk.gmail });
      toast.show(t.gmailDisconnected, 'success');
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });

  return (
    <Section id="gmail" title={t.sections.gmail} lede={t.gmailLede}>
      {callbackError && (
        <p
          role="alert"
          className="mb-4 rounded-md border border-danger/40 bg-danger-soft p-3 text-sm text-ink"
        >
          {callbackError}
        </p>
      )}
      {gmail.isPending ? (
        <Skeleton className="h-16" />
      ) : gmail.isError ? (
        <ErrorState error={gmail.error} onRetry={() => void gmail.refetch()} />
      ) : !gmail.data.configured ? (
        <p className="text-ink-2">{t.gmailNotConfigured}</p>
      ) : gmail.data.linked ? (
        <div className="flex flex-col gap-4 sm:flex-row sm:items-center">
          <div className="min-w-0 flex-1">
            <p className="text-ink wrap-anywhere">
              {fmt(t.gmailSendingAs, { sender: gmail.data.sender ?? t.gmailYourAccount })}
            </p>
            {gmail.data.linkedAt && (
              <p className="text-sm text-ink-3">
                {fmt(t.gmailSince, { date: formatDate(gmail.data.linkedAt) })}
              </p>
            )}
          </div>
          <Button
            variant="secondary"
            className="self-start sm:self-auto"
            loading={disconnect.isPending}
            onClick={() => disconnect.mutate()}
          >
            {t.gmailDisconnect}
          </Button>
        </div>
      ) : (
        <div className="flex flex-col items-start gap-4 sm:flex-row sm:items-center">
          <p className="min-w-0 flex-1 text-ink-2">{t.gmailNotLinked}</p>
          <Button
            variant="primary"
            icon="external"
            loading={connect.isPending}
            onClick={() => connect.mutate()}
          >
            {t.gmailConnect}
          </Button>
        </div>
      )}
    </Section>
  );
}

function ChannelsSection() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const channels = useQuery({
    queryKey: qk.channels,
    queryFn: ({ signal }) => notificationsApi.channels(signal),
  });
  const [kind, setKind] = useState<(typeof TYPED_CHANNEL_KINDS)[number]>('EMAIL');
  const [typed, setTarget] = useState<string | null>(null);
  const me = useQuery({ queryKey: qk.me, queryFn: ({ signal }) => identityApi.me(signal) });
  // Email is what nearly everyone adds first, and to the address they signed up with.
  const ownEmail = channels.data?.some((c) => c.kind === 'EMAIL') ? '' : (me.data?.email ?? '');
  const target = typed ?? (kind === 'EMAIL' ? ownEmail : '');

  const update = useMutation({
    mutationFn: (c: Channel) => notificationsApi.updateChannel(c),
    onMutate: (c) => {
      const previous = queryClient.getQueryData<Channel[]>(qk.channels);
      queryClient.setQueryData<Channel[]>(qk.channels, (old) => old?.map((x) => (x.id === c.id ? c : x)));
      return { previous };
    },
    onSuccess: (c) => {
      queryClient.setQueryData<Channel[]>(qk.channels, (old) => old?.map((x) => (x.id === c.id ? c : x)));
    },
    onError: (e, _c, ctx) => {
      queryClient.setQueryData(qk.channels, ctx?.previous);
      toast.show(messageOf(e), 'error');
    },
  });
  const add = useMutation({
    mutationFn: () => notificationsApi.addChannel({ kind, target: target.trim(), enabled: true }),
    onSuccess: (c) => {
      queryClient.setQueryData<Channel[]>(qk.channels, (old) => [...(old ?? []), c]);
      setTarget(null);
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  const remove = useMutation({
    mutationFn: (id: string) => notificationsApi.deleteChannel(id),
    onError: (e) => {
      toast.show(messageOf(e), 'error');
      void queryClient.invalidateQueries({ queryKey: qk.channels });
    },
  });
  const undoable = useUndoable();
  const removeChannel = (c: Channel, at: number) =>
    undoable({
      message: fmt(t.channelRemoved, { kind: t.channelKinds[c.kind] }),
      apply: () =>
        queryClient.setQueryData<Channel[]>(qk.channels, (old) => old?.filter((x) => x.id !== c.id)),
      revert: () => queryClient.setQueryData<Channel[]>(qk.channels, (old) => putBack(old, c, at)),
      commit: () => remove.mutate(c.id),
    });
  const test = useMutation({
    mutationFn: (id: string) => notificationsApi.testChannel(id),
    onSuccess: () => toast.show(t.testSent, 'success'),
    onError: (e) => toast.show(messageOf(e), 'error'),
  });

  return (
    <Section id="channels" title={t.sections.channels}>
      {channels.isPending ? (
        <Skeleton className="h-24" />
      ) : channels.isError ? (
        <ErrorState error={channels.error} onRetry={() => void channels.refetch()} />
      ) : channels.data.length === 0 ? (
        <EmptyState body={t.noChannels} className="mb-5" />
      ) : (
        <ul className="mb-5 flex flex-col divide-y divide-line rounded-md border border-line">
          {channels.data.map((c, i) => (
            <li key={c.id} className="flex flex-wrap items-center gap-x-3 gap-y-1 px-4 py-3">
              {/* On a phone the address gets the whole width, and the controls the row under it. */}
              <div className="w-full min-w-0 sm:w-auto sm:flex-1">
                <p className="font-medium text-ink">{t.channelKinds[c.kind]}</p>
                <p className="truncate text-sm text-ink-3">{c.target}</p>
                {!c.enabled && c.disabledReason && (
                  <p className="text-sm text-warm">{fmt(t.channelDisabled, { reason: c.disabledReason })}</p>
                )}
              </div>
              <Switch
                checked={c.enabled}
                label={`${t.channelEnabled}: ${t.channelKinds[c.kind]}`}
                onChange={(enabled) => update.mutate({ ...c, enabled })}
              />
              <Button size="sm" variant="ghost" onClick={() => test.mutate(c.id)} disabled={!c.enabled}>
                {t.testChannel}
              </Button>
              <IconButton
                icon="trash"
                size="sm"
                className="max-sm:ml-auto"
                label={`${en.app.remove}: ${t.channelKinds[c.kind]}`}
                onClick={() => removeChannel(c, i)}
              />
            </li>
          ))}
        </ul>
      )}
      <div className="flex flex-col gap-6">
        <WebPushConnect />
        <TelegramConnect />
        <form
          className="grid gap-4 sm:grid-cols-[12rem_1fr_auto] sm:items-end"
          onSubmit={(e) => {
            e.preventDefault();
            if (target.trim()) add.mutate();
          }}
        >
          <Field label={t.addChannel}>
            <Select
              value={kind}
              onChange={(e) => {
                setKind(e.target.value as (typeof TYPED_CHANNEL_KINDS)[number]);
                setTarget(null);
              }}
            >
              {TYPED_CHANNEL_KINDS.map((k) => (
                <option key={k} value={k}>
                  {t.channelKinds[k]}
                </option>
              ))}
            </Select>
          </Field>
          <Field label={t.channelTargets[kind]} hint={t.channelHints[kind]}>
            <Input
              value={target}
              onChange={(e) => setTarget(e.target.value)}
              type={kind === 'EMAIL' ? 'email' : 'text'}
            />
          </Field>
          <Button
            type="submit"
            icon="plus"
            disabled={!target.trim()}
            loading={add.isPending}
            className="sm:mb-7"
          >
            {t.addChannel}
          </Button>
        </form>
      </div>
    </Section>
  );
}

const BIND_POLL_MS = 2000;

/** Telegram links through the bot: a typed chat id proves nothing, so the server refuses one. */
function TelegramConnect() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [code, setCode] = useState<string | null>(null);
  const start = useMutation({
    mutationFn: () => notificationsApi.telegramBind(),
    onSuccess: (bind) => {
      setCode(bind.code);
      queryClient.setQueryData(['telegram-bind', bind.code], bind);
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  const status = useQuery({
    queryKey: ['telegram-bind', code ?? ''],
    queryFn: ({ signal }) => notificationsApi.telegramBindStatus(code ?? '', signal),
    enabled: Boolean(code),
    staleTime: 0,
    refetchInterval: (q) => (q.state.data?.status === 'PENDING' ? BIND_POLL_MS : false),
  });
  const bind = status.data;
  useEffect(() => {
    if (bind?.status === 'BOUND') {
      void queryClient.invalidateQueries({ queryKey: qk.channels });
      toast.show(t.telegramBound, 'success');
      setCode(null);
    }
  }, [bind?.status, queryClient, toast]);

  return (
    <div className="flex flex-col gap-2 border-t border-line pt-5">
      <h3 className="font-sans text-base font-semibold tracking-normal">{t.channelKinds.TELEGRAM}</h3>
      <p className="text-sm text-ink-2">{t.channelHints.TELEGRAM}</p>
      {code && bind?.status === 'PENDING' ? (
        <div className="flex flex-wrap items-center gap-3" role="status">
          {bind.link && (
            <a
              href={bind.link}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center gap-1.5 font-medium text-accent-strong hover:underline"
            >
              {t.telegramOpen}
              <Icon name="external" size={14} />
            </a>
          )}
          <span className="text-sm text-ink-3">{t.telegramWaiting}</span>
          <Button size="sm" variant="ghost" onClick={() => setCode(null)}>
            {en.app.cancel}
          </Button>
        </div>
      ) : (
        <div className="flex flex-wrap items-center gap-3">
          <Button icon="send" loading={start.isPending} onClick={() => start.mutate()}>
            {t.telegramConnect}
          </Button>
          {bind?.status === 'EXPIRED' && <span className="text-sm text-warm">{t.telegramExpired}</span>}
        </div>
      )}
    </div>
  );
}

function WebPushConnect() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const subscribe = useMutation({
    mutationFn: async () => {
      const sub = await subscribeToPush(async () => (await notificationsApi.webPushKey()).publicKey);
      return notificationsApi.addChannel({
        kind: 'WEB_PUSH',
        target: sub.endpoint,
        keys: sub.keys,
        enabled: true,
      });
    },
    onSuccess: (c) => {
      queryClient.setQueryData<Channel[]>(qk.channels, (old) => [
        ...(old ?? []).filter((x) => x.id !== c.id),
        c,
      ]);
      toast.show(t.webPushOn, 'success');
    },
    onError: (e) =>
      toast.show(
        e instanceof ApiError && e.code === 'web-push-disabled' ? t.webPushDisabled : messageOf(e),
        'error',
      ),
  });
  const blocker = pushBlocker();
  if (blocker === 'unsupported') return null;
  if (blocker !== 'none') {
    return (
      <div className="flex flex-col gap-2 border-t border-line pt-5">
        <h3 className="font-sans text-base font-semibold tracking-normal">{t.channelKinds.WEB_PUSH}</h3>
        {blocker === 'add-to-home-screen' ? (
          <>
            <p className="text-sm text-ink-2">{t.iosPushLede}</p>
            <ol className="list-decimal space-y-1 pl-5 text-sm text-ink-2">
              {t.iosPushSteps.map((step) => (
                <li key={step}>{step}</li>
              ))}
            </ol>
          </>
        ) : (
          <p className="text-sm text-ink-2">{t.iosPushUpdate}</p>
        )}
      </div>
    );
  }
  return (
    <div className="flex flex-col gap-2 border-t border-line pt-5">
      <h3 className="font-sans text-base font-semibold tracking-normal">{t.channelKinds.WEB_PUSH}</h3>
      <p className="text-sm text-ink-2">{t.channelHints.WEB_PUSH}</p>
      <div>
        <Button icon="bell" loading={subscribe.isPending} onClick={() => subscribe.mutate()}>
          {t.webPushConnect}
        </Button>
      </div>
    </div>
  );
}

const MIN_FIT_OPTIONS = [50, 60, 70, 75, 80, 85, 90, 95, 100];

function AlertsSection() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const prefs = useQuery({
    queryKey: qk.notificationPrefs,
    queryFn: ({ signal }) => notificationsApi.preferences(signal),
  });
  const channels = useQuery({
    queryKey: qk.channels,
    queryFn: ({ signal }) => notificationsApi.channels(signal),
  });
  // Only offer the ways the user has actually set up; a switch for Telegram before it is connected does nothing.
  const setUp = CHANNEL_KINDS.filter((k) => channels.data?.some((c) => c.kind === k));
  const [edit, setEdit] = useState<NotificationPrefs | null>(null);
  const value = edit ?? prefs.data;
  const save = useMutation({
    mutationFn: (v: NotificationPrefs) => notificationsApi.savePreferences(v),
    onSuccess: (v) => {
      queryClient.setQueryData(qk.notificationPrefs, v);
      setEdit(null);
      toast.show(en.app.saved, 'success');
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  return (
    <Section id="alerts" title={t.sections.alerts} lede={t.alertsLede}>
      {prefs.isError ? (
        <ErrorState error={prefs.error} onRetry={() => void prefs.refetch()} />
      ) : !value ? (
        <Skeleton className="h-24" />
      ) : (
        <form
          className="flex flex-col gap-5"
          onSubmit={(e) => {
            e.preventDefault();
            save.mutate(value);
          }}
        >
          <div className="flex items-center gap-3">
            <Switch
              checked={Boolean(value.quietHours)}
              label={t.quietOn}
              onChange={(on) =>
                setEdit({
                  ...value,
                  quietHours: on ? { start: '22:00', end: '07:00' } : null,
                  timezone: deviceZone(),
                })
              }
            />
            <span className="text-ink">{t.quietOn}</span>
          </div>
          {value.quietHours && (
            <div className="grid max-w-sm grid-cols-2 gap-4">
              <Field label={t.quietFrom}>
                <Input
                  type="time"
                  value={value.quietHours.start}
                  onChange={(e) =>
                    value.quietHours &&
                    setEdit({ ...value, quietHours: { ...value.quietHours, start: e.target.value } })
                  }
                />
              </Field>
              <Field label={t.quietTo}>
                <Input
                  type="time"
                  value={value.quietHours.end}
                  onChange={(e) =>
                    value.quietHours &&
                    setEdit({ ...value, quietHours: { ...value.quietHours, end: e.target.value } })
                  }
                />
              </Field>
            </div>
          )}
          <div className="grid max-w-xl gap-4 sm:grid-cols-2">
            <Field label={t.applyNowMinFit} hint={t.applyNowMinFitHint}>
              <Select
                value={value.applyNowMinFit}
                onChange={(e) => setEdit({ ...value, applyNowMinFit: Number(e.target.value) })}
              >
                {MIN_FIT_OPTIONS.map((n) => (
                  <option key={n} value={n}>
                    {n}
                  </option>
                ))}
              </Select>
            </Field>
            <Field label={t.dailyPushCap} hint={t.dailyPushCapHint}>
              <Input
                type="number"
                min={0}
                max={100}
                inputMode="numeric"
                value={value.dailyPushCap}
                onChange={(e) =>
                  setEdit({ ...value, dailyPushCap: Math.max(0, Math.min(100, Number(e.target.value) || 0)) })
                }
              />
            </Field>
          </div>
          <div className="flex flex-col gap-4">
            <div className="flex items-center gap-3">
              <Switch
                checked={value.digestEnabled}
                label={t.digestOn}
                onChange={(digestEnabled) => setEdit({ ...value, digestEnabled })}
              />
              <span className="text-ink">{t.digestOn}</span>
            </div>
            {value.digestEnabled && (
              <Field label={t.digestTime} className="w-44">
                <Input
                  type="time"
                  value={value.digestTime}
                  onChange={(e) => setEdit({ ...value, digestTime: e.target.value })}
                />
              </Field>
            )}
          </div>
          {value.email && <p className="text-sm text-ink-3">{fmt(t.digestTo, { email: value.email })}</p>}
          {setUp.length > 0 && (
            <fieldset className="flex flex-col gap-2">
              <legend className="mb-1 text-sm font-medium text-ink">{t.useChannels}</legend>
              {setUp.map((k) => (
                <div key={k} className="flex items-center gap-3">
                  <Switch
                    checked={value.channels[k] ?? true}
                    label={t.channelKinds[k]}
                    onChange={(on) => setEdit({ ...value, channels: { ...value.channels, [k]: on } })}
                  />
                  <span className="text-ink-2">{t.channelKinds[k]}</span>
                </div>
              ))}
            </fieldset>
          )}
          <SaveBar dirty={edit !== null} saving={save.isPending} onDiscard={() => setEdit(null)} />
        </form>
      )}
    </Section>
  );
}

const USAGE_DAYS = 30;

/**
 * How much AI help the student used. Students see requests in plain names; the cost, the daily chart
 * and the raw purpose keys are for whoever runs the server.
 */
function UsageSection({ isAdmin }: { isAdmin: boolean }) {
  const usage = useQuery({
    queryKey: qk.llmUsage(USAGE_DAYS),
    queryFn: ({ signal }) => llmApi.usage(USAGE_DAYS, signal),
  });
  const usd = (n: number) => `$${n.toFixed(n < 1 ? 3 : 2)}`;
  const data = usage.data;
  // Rows come per day, provider and purpose; the chart wants one bar per day.
  const perDay = useMemo(() => {
    const map = new Map<string, number>();
    for (const row of data?.rows ?? []) map.set(row.day, (map.get(row.day) ?? 0) + row.calls);
    return [...map.entries()].sort(([a], [b]) => a.localeCompare(b));
  }, [data]);
  const perPurpose = useMemo(() => {
    const map = new Map<string, { calls: number; costUsd: number }>();
    for (const row of data?.rows ?? []) {
      const key = isAdmin ? (row.purpose ?? '—') : purposeName(row.purpose);
      const cur = map.get(key) ?? { calls: 0, costUsd: 0 };
      map.set(key, { calls: cur.calls + row.calls, costUsd: cur.costUsd + row.costUsd });
    }
    return [...map.entries()].sort(([, a], [, b]) => b.calls - a.calls);
  }, [data, isAdmin]);
  const todayCalls = data?.today?.userCalls ?? null;
  const capCalls = data?.limits?.userDailyCalls ?? null;
  const count = (n: number) => n.toLocaleString('en-GB');

  return (
    <Section id="usage" title={t.sections.usage} lede={t.usageLede}>
      {usage.isPending ? (
        <Skeleton className="h-48" />
      ) : usage.isError ? (
        <ErrorState error={usage.error} onRetry={() => void usage.refetch()} />
      ) : usage.data.totalCalls === 0 && perDay.length === 0 ? (
        <p className="text-ink-2">{t.usageEmpty}</p>
      ) : (
        <div className="flex flex-col gap-6">
          {todayCalls !== null && capCalls !== null && capCalls > 0 && (
            <div>
              <p className="text-sm text-ink-2">
                {fmt(t.usageToday, { calls: count(todayCalls), cap: count(capCalls) })}
              </p>
              <div
                className="mt-2 h-2 rounded-full bg-raised"
                role="meter"
                aria-label={t.usageTodayLabel}
                aria-valuemin={0}
                aria-valuemax={capCalls}
                aria-valuenow={todayCalls}
              >
                <div
                  className="h-full rounded-full bg-accent"
                  style={{ width: `${Math.min(100, (todayCalls / capCalls) * 100)}%` }}
                />
              </div>
            </div>
          )}
          <dl className="grid grid-cols-2 gap-4 sm:max-w-md">
            <div>
              <dt className="text-sm text-ink-2">{fmt(t.usageCalls, { days: USAGE_DAYS })}</dt>
              <dd className="font-display text-2xl font-semibold figure">{count(usage.data.totalCalls)}</dd>
            </div>
            {isAdmin && (
              <div>
                <dt className="text-sm text-ink-2">{t.usageCost}</dt>
                <dd className="font-display text-2xl font-semibold figure">{usd(usage.data.totalCostUsd)}</dd>
              </div>
            )}
          </dl>
          {isAdmin && perDay.length > 0 && (
            <BarChart
              valueLabel={t.usageRequests}
              data={perDay.map(([day, calls]) => ({ key: day, label: formatDate(day), value: calls }))}
            />
          )}
          {perPurpose.length > 0 && (
            <div>
              <h3 className="mb-2 font-sans text-base font-semibold tracking-normal">{t.usagePurpose}</h3>
              <table className="w-full max-w-md text-sm">
                <tbody>
                  {perPurpose.map(([purpose, p]) => (
                    <tr key={purpose} className="border-b border-line">
                      <th scope="row" className="py-1.5 text-left font-normal text-ink-2">
                        {purpose}
                      </th>
                      <td className="py-1.5 text-right figure">{count(p.calls)}</td>
                      {isAdmin && <td className="py-1.5 text-right text-ink-3 figure">{usd(p.costUsd)}</td>}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}
    </Section>
  );
}

/** Purpose keys from the AI gateway, in the words of the feature the student used. */
function purposeName(purpose: string | null | undefined): string {
  const key = (purpose ?? '').toLowerCase();
  if (key.startsWith('agent') || key.startsWith('copilot')) return t.usagePurposes.copilot;
  if (key.startsWith('tailor') || key.startsWith('cover') || key.includes('ats')) return t.usagePurposes.cv;
  if (key.startsWith('embed') || key.startsWith('rerank') || key.includes('match'))
    return t.usagePurposes.matching;
  return t.usagePurposes.other;
}

function AppearanceSection() {
  const choice = useThemeChoice();
  return (
    <Section id="appearance" title={t.sections.appearance}>
      <Field label={t.theme} className="max-w-xs">
        <Select value={choice} onChange={(e) => setThemeChoice(e.target.value as ThemeChoice)}>
          {(['system', 'light', 'dark'] as const).map((c) => (
            <option key={c} value={c}>
              {t.themes[c]}
            </option>
          ))}
        </Select>
      </Field>
    </Section>
  );
}

/** Shown only where it can be done, and gone once it has been. */
function AppSection() {
  const { way, install } = useInstall();
  if (way === 'installed' || way === 'none') return null;
  return (
    <Section id="app" title={t.sections.app} lede={t.appLede}>
      {way === 'button' ? (
        <Button icon="download" onClick={() => void install()}>
          {t.install}
        </Button>
      ) : (
        <p className="text-ink">{t.installApple}</p>
      )}
    </Section>
  );
}

/** A copy to keep: everything as one file, or the applications as a table for a spreadsheet. */
function ExportSection() {
  const toast = useToast();
  const day = new Date().toISOString().slice(0, 10);
  const everything = useMutation({
    mutationFn: async () => {
      const data = await collectMyData();
      saveFile(`jobradar-my-data-${day}.json`, JSON.stringify(data, null, 2), 'application/json');
    },
    onSuccess: () => toast.show(t.exported, 'success'),
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  const table = useMutation({
    mutationFn: async () => {
      const { items } = await applicationsApi.listAll();
      saveFile(`jobradar-applications-${day}.csv`, applicationsCsv(items), 'text/csv');
    },
    onSuccess: () => toast.show(t.exported, 'success'),
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  return (
    <Section id="export" title={t.sections.export} lede={t.exportLede}>
      <div className="flex flex-wrap gap-2">
        <Button icon="download" loading={everything.isPending} onClick={() => everything.mutate()}>
          {t.exportAll}
        </Button>
        <Button icon="download" loading={table.isPending} onClick={() => table.mutate()}>
          {t.exportApplications}
        </Button>
      </div>
    </Section>
  );
}

function DeleteSection() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [typed, setTyped] = useState('');
  const remove = useMutation({
    mutationFn: () => identityApi.deleteMe(),
    onSuccess: () => {
      queryClient.clear();
      clearDrafts();
      void navigate('/sign-in', { replace: true });
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  return (
    <Section id="danger" title={t.sections.danger} lede={t.deleteLede}>
      <form
        className="flex flex-col gap-4 sm:flex-row sm:items-end"
        onSubmit={(e) => {
          e.preventDefault();
          if (typed === t.deleteWord) remove.mutate();
        }}
      >
        <Field label={fmt(t.deleteType, { word: t.deleteWord })} className="sm:w-64">
          <Input
            value={typed}
            onChange={(e) => setTyped(e.target.value)}
            autoComplete="off"
            spellCheck={false}
          />
        </Field>
        <Button type="submit" variant="danger" disabled={typed !== t.deleteWord} loading={remove.isPending}>
          {remove.isPending ? t.deleting : t.deleteAction}
        </Button>
      </form>
    </Section>
  );
}
