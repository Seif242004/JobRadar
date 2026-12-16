import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState, type ReactNode } from 'react';
import { useNavigate } from 'react-router';
import { identityApi } from '@/api/identity';
import { llmApi } from '@/api/llm';
import { CHANNEL_KINDS, notificationsApi, type Channel, type NotificationPrefs } from '@/api/notifications';
import { profileApi } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { BarChart } from '@/components/ui/BarChart';
import { Button, IconButton } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Field, Input, Select, Switch } from '@/components/ui/Field';
import { Page, Panel } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { useProfile } from '@/features/matches/useProfile';
import { PreferencesForm } from '@/features/onboarding/PreferencesForm';
import { formToPrefs, prefsToForm, type PreferencesFormValue } from '@/features/onboarding/prefsForm';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';
import { setThemeChoice, useThemeChoice, type ThemeChoice } from '@/lib/theme';
import { formatDate } from '@/lib/time';

const t = en.settings;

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
    <Panel aria-labelledby={`${id}-title`} id={id} className="scroll-mt-20 p-5 md:p-6">
      <h2 id={`${id}-title`} className="text-xl font-semibold">
        {title}
      </h2>
      {lede && <p className="mt-1 max-w-prose text-ink-2">{lede}</p>}
      <div className="mt-5">{children}</div>
    </Panel>
  );
}

const SECTION_IDS = ['account', 'preferences', 'channels', 'quiet', 'usage', 'appearance', 'danger'] as const;

export function SettingsPage() {
  return (
    <Page title={t.title}>
      <div className="grid gap-8 lg:grid-cols-[12rem_1fr]">
        <nav aria-label={t.title} className="hidden lg:block">
          <ul className="sticky top-20 flex flex-col gap-0.5">
            {SECTION_IDS.map((id) => (
              <li key={id}>
                <a
                  href={`#${id}`}
                  className="block rounded-sm px-3 py-1.5 text-sm text-ink-2 hover:bg-raised hover:text-ink"
                >
                  {t.sections[id]}
                </a>
              </li>
            ))}
          </ul>
        </nav>
        <div className="flex min-w-0 flex-col gap-6">
          <AccountSection />
          <PreferencesSection />
          <ChannelsSection />
          <QuietHoursSection />
          <UsageSection />
          <AppearanceSection />
          <DeleteSection />
        </div>
      </div>
    </Page>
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
    <Section id="preferences" title={t.sections.preferences} lede={en.onboarding.prefsLede}>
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
          <div>
            <Button type="submit" variant="primary" disabled={!form} loading={save.isPending}>
              {en.app.save}
            </Button>
          </div>
        </form>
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
  const [kind, setKind] = useState<Channel['kind']>('NTFY');
  const [target, setTarget] = useState('');

  const update = useMutation({
    mutationFn: (c: Channel) => notificationsApi.updateChannel(c),
    onMutate: (c) => {
      const previous = queryClient.getQueryData<Channel[]>(qk.channels);
      queryClient.setQueryData<Channel[]>(qk.channels, (old) => old?.map((x) => (x.id === c.id ? c : x)));
      return { previous };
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
      setTarget('');
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  const remove = useMutation({
    mutationFn: (id: string) => notificationsApi.deleteChannel(id),
    onSuccess: (_v, id) =>
      queryClient.setQueryData<Channel[]>(qk.channels, (old) => old?.filter((c) => c.id !== id)),
    onError: (e) => toast.show(messageOf(e), 'error'),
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
          {channels.data.map((c) => (
            <li key={c.id} className="flex flex-wrap items-center gap-3 px-4 py-3">
              <div className="min-w-0 flex-1">
                <p className="font-medium text-ink">{t.channelKinds[c.kind]}</p>
                <p className="truncate text-sm text-ink-3">{c.target}</p>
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
                label={`${en.app.remove}: ${t.channelKinds[c.kind]}`}
                onClick={() => remove.mutate(c.id)}
              />
            </li>
          ))}
        </ul>
      )}
      <form
        className="grid gap-4 sm:grid-cols-[12rem_1fr_auto] sm:items-end"
        onSubmit={(e) => {
          e.preventDefault();
          if (target.trim()) add.mutate();
        }}
      >
        <Field label={t.addChannel}>
          <Select value={kind} onChange={(e) => setKind(e.target.value as Channel['kind'])}>
            {CHANNEL_KINDS.map((k) => (
              <option key={k} value={k}>
                {t.channelKinds[k]}
              </option>
            ))}
          </Select>
        </Field>
        <Field label={t.channelKinds[kind]} hint={t.channelHints[kind]}>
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
    </Section>
  );
}

function QuietHoursSection() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const prefs = useQuery({
    queryKey: qk.notificationPrefs,
    queryFn: ({ signal }) => notificationsApi.preferences(signal),
  });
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
    <Section id="quiet" title={t.sections.quiet} lede={t.quietLede}>
      {!value ? (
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
                setEdit({ ...value, quietHours: on ? { start: '22:00', end: '07:00' } : null })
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
          <Field label={t.applyNowMinFit} className="max-w-sm">
            <Select
              value={value.applyNowMinFit}
              onChange={(e) => setEdit({ ...value, applyNowMinFit: Number(e.target.value) })}
            >
              {[70, 75, 80, 85, 90, 95].map((n) => (
                <option key={n} value={n}>
                  {n}
                </option>
              ))}
            </Select>
          </Field>
          <div>
            <Button type="submit" variant="primary" disabled={!edit} loading={save.isPending}>
              {en.app.save}
            </Button>
          </div>
        </form>
      )}
    </Section>
  );
}

const USAGE_DAYS = 30;

function UsageSection() {
  const usage = useQuery({
    queryKey: qk.llmUsage(USAGE_DAYS),
    queryFn: ({ signal }) => llmApi.usage(USAGE_DAYS, signal),
  });
  const usd = (n: number) => `$${n.toFixed(n < 1 ? 3 : 2)}`;
  return (
    <Section id="usage" title={t.sections.usage} lede={fmt(t.usageLede, { days: USAGE_DAYS })}>
      {usage.isPending ? (
        <Skeleton className="h-48" />
      ) : usage.isError ? (
        <ErrorState error={usage.error} onRetry={() => void usage.refetch()} />
      ) : usage.data.days.every((d) => d.calls === 0) ? (
        <p className="text-ink-2">{t.usageEmpty}</p>
      ) : (
        <div className="flex flex-col gap-6">
          <dl className="grid gap-4 sm:grid-cols-3">
            <div>
              <dt className="text-sm text-ink-2">{t.usageCalls}</dt>
              <dd className="font-display text-2xl font-semibold tabular">
                {usage.data.days.reduce((s, d) => s + d.calls, 0)}
              </dd>
            </div>
            <div>
              <dt className="text-sm text-ink-2">{t.usageCost}</dt>
              <dd className="font-display text-2xl font-semibold tabular">
                {usd(usage.data.days.reduce((s, d) => s + d.costUsd, 0))}
              </dd>
            </div>
            {usage.data.budget && (
              <div>
                <dt className="text-sm text-ink-2">
                  {fmt(t.usageToday, {
                    calls: usage.data.budget.usedTodayCalls,
                    cap: usage.data.budget.dailyCalls,
                  })}
                </dt>
                <dd className="mt-2">
                  <div
                    className="h-2 rounded-full bg-raised"
                    role="meter"
                    aria-label={t.usageCalls}
                    aria-valuemin={0}
                    aria-valuemax={usage.data.budget.dailyCalls}
                    aria-valuenow={usage.data.budget.usedTodayCalls}
                  >
                    <div
                      className="h-full rounded-full bg-accent"
                      style={{
                        width: `${Math.min(100, (usage.data.budget.usedTodayCalls / Math.max(1, usage.data.budget.dailyCalls)) * 100)}%`,
                      }}
                    />
                  </div>
                </dd>
              </div>
            )}
          </dl>
          <BarChart
            valueLabel={t.usageCalls}
            data={usage.data.days.map((d) => ({ key: d.date, label: formatDate(d.date), value: d.calls }))}
          />
          {usage.data.byPurpose.length > 0 && (
            <div>
              <h3 className="mb-2 font-sans text-base font-semibold tracking-normal">{t.usagePurpose}</h3>
              <table className="w-full max-w-md text-sm">
                <tbody>
                  {usage.data.byPurpose.map((p) => (
                    <tr key={p.purpose} className="border-b border-line">
                      <th scope="row" className="py-1.5 text-left font-normal text-ink-2">
                        {p.purpose}
                      </th>
                      <td className="py-1.5 text-right tabular">
                        {p.calls} {t.usageCalls}
                      </td>
                      <td className="py-1.5 text-right text-ink-3 tabular">{usd(p.costUsd)}</td>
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

function DeleteSection() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [typed, setTyped] = useState('');
  const remove = useMutation({
    mutationFn: () => identityApi.deleteMe(),
    onSuccess: () => {
      queryClient.clear();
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
