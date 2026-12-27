import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useMemo, useState } from 'react';
import { ingestionApi, type Source, type SourceStats } from '@/api/ingestion';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Field, Input, Switch } from '@/components/ui/Field';
import { Icon } from '@/components/ui/Icon';
import { Panel } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { ContactList } from '@/features/settings/ContactList';
import { formatSchedule, sourceName } from '@/features/settings/sources';
import { admin as t } from '@/i18n/admin';
import { settings as settingsText } from '@/i18n/settings';
import { fmt } from '@/i18n/fmt';
import { ApiError, messageOf } from '@/lib/http/errors';
import { formatAgeSince, formatDateTime } from '@/lib/time';
import { groupOf, type SourceGroup } from './health';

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
/** What an admin might act on first; the long list of healthy ones after it. */
const GROUPS: SourceGroup[] = ['attention', 'paused', 'refused', 'setup', 'working', 'off'];
/** Open from the start; the others are one tap away. */
const OPEN: SourceGroup[] = ['attention', 'paused'];

type Brings = Map<string, SourceStats['sources'][number]>;

/** Every source, what it brings and how it is doing, with a switch for each. */
export function Sources() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [typed, setTyped] = useState('');
  const sources = useQuery({ queryKey: qk.sources, queryFn: ({ signal }) => ingestionApi.sources(signal) });
  const stats = useQuery({
    queryKey: qk.sourceStats,
    queryFn: ({ signal }) => ingestionApi.sourceStats(signal),
    retry: (n, e) => !(e instanceof ApiError && e.status === 404) && n < 2,
  });
  const pause = useMutation({
    mutationFn: ({ key, paused }: { key: string; paused: boolean }) => ingestionApi.setPaused(key, paused),
    onMutate: async ({ key, paused }) => {
      // Flip the switch at once; the next GET brings the real health back.
      await queryClient.cancelQueries({ queryKey: qk.sources, exact: true });
      const before = queryClient.getQueryData<Source[]>(qk.sources);
      queryClient.setQueryData<Source[]>(qk.sources, (list) =>
        list?.map((s) => (s.key === key ? { ...s, paused, health: paused ? 'PAUSED' : afterPause(s) } : s)),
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
    onSettled: () => queryClient.invalidateQueries({ queryKey: qk.sources, exact: true }),
  });
  const all = useMemo(() => sources.data ?? [], [sources.data]);
  const paused = all.filter((s) => s.paused);
  const turnAllOn = useMutation({
    mutationFn: async () => {
      for (const s of paused) await ingestionApi.setPaused(s.key, false);
    },
    onSuccess: () => toast.show(t.turnedAllOn, 'success'),
    onError: (e) => toast.show(messageOf(e), 'error'),
    onSettled: () => queryClient.invalidateQueries({ queryKey: qk.sources, exact: true }),
  });
  const q = typed.trim().toLowerCase();
  const groups = useMemo(() => {
    const byGroup = new Map<SourceGroup, Source[]>();
    for (const s of all) {
      if (q && !sourceName(s.key, s.companyName).toLowerCase().includes(q) && !s.key.includes(q)) continue;
      const g = groupOf(s);
      byGroup.set(g, [...(byGroup.get(g) ?? []), s]);
    }
    for (const list of byGroup.values()) {
      list.sort((a, b) => sourceName(a.key, a.companyName).localeCompare(sourceName(b.key, b.companyName)));
    }
    return byGroup;
  }, [all, q]);
  const brings: Brings | undefined = useMemo(
    () => stats.data && new Map(stats.data.sources.flatMap((s) => (s.key ? [[s.key, s] as const] : []))),
    [stats.data],
  );

  if (sources.isPending) return <Skeleton className="h-64" />;
  if (sources.isError) return <ErrorState error={sources.error} onRetry={() => void sources.refetch()} />;
  if (all.length === 0) return <EmptyState body={settingsText.sourcesEmpty} />;
  const on = all.filter((s) => !s.paused && groupOf(s) !== 'off').length;
  return (
    <Panel aria-labelledby="sources-title" className="p-5 md:p-6">
      <h2 id="sources-title" className="text-xl font-semibold">
        {t.sourcesTitle}
      </h2>
      <p className="mt-1 max-w-prose text-ink-2">{settingsText.sourcesLede}</p>
      {stats.data && (
        <p className="mt-3 font-medium">
          {fmt(t.sourcesSummary, {
            on,
            jobs: stats.data.openJobs.toLocaleString('en-GB'),
            new: stats.data.newToday.toLocaleString('en-GB'),
          })}
        </p>
      )}
      <div className="mt-4 flex flex-wrap items-end justify-between gap-3">
        <Field label={t.sourceSearch} className="w-full sm:max-w-xs">
          <Input type="search" value={typed} onChange={(e) => setTyped(e.target.value)} />
        </Field>
        {paused.length > 1 && (
          <Button loading={turnAllOn.isPending} onClick={() => turnAllOn.mutate()}>
            {fmt(t.turnAllOn, { n: paused.length })}
          </Button>
        )}
      </div>
      {groups.size === 0 && <p className="mt-5 text-ink-2">{t.sourcesNoMatch}</p>}
      <div className="mt-5 flex flex-col gap-2">
        {GROUPS.map((id) => {
          const list = groups.get(id);
          if (!list) return null;
          const hint = (t.sourceGroupHints as Partial<Record<SourceGroup, string>>)[id];
          return (
            // A search opens every group it finds something in.
            <details key={`${id}${q ? '-found' : ''}`} open={q !== '' || OPEN.includes(id)} className="group">
              <summary className="flex min-h-11 cursor-pointer list-none items-center gap-2 font-semibold [&::-webkit-details-marker]:hidden">
                <Icon name="chevronRight" size={16} className="transition-transform group-open:rotate-90" />
                {fmt(t.sourceGroups[id], { n: list.length })}
              </summary>
              {hint && <p className="mb-1 max-w-prose text-sm text-ink-3">{hint}</p>}
              <ul className="flex flex-col divide-y divide-line">
                {list.map((source) => (
                  <SourceRow
                    key={source.key}
                    source={source}
                    brings={brings && (brings.get(source.key) ?? null)}
                    onPause={(p) => pause.mutate({ key: source.key, paused: p })}
                  />
                ))}
              </ul>
            </details>
          );
        })}
      </div>
    </Panel>
  );
}

/** Until the server answers, a source switched back on is as good as its last read. */
const afterPause = (s: Source) =>
  s.health !== 'PAUSED' ? s.health : s.lastRun?.status === 'SUCCEEDED' ? 'OK' : 'WAITING';

function SourceRow({
  source,
  brings,
  onPause,
}: {
  source: Source;
  /** undefined: the server does not count jobs yet; null: none open now. */
  brings: SourceStats['sources'][number] | null | undefined;
  onPause: (paused: boolean) => void;
}) {
  const name = sourceName(source.key, source.companyName);
  const health = source.health;
  const label = (t.sourceHealth as Record<string, string>)[health] ?? health;
  const hint =
    (t.sourceOffReason as Record<string, string>)[source.offReason ?? ''] ??
    (t.sourceHealthHint as Record<string, string>)[health];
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
        {brings !== undefined && health !== 'OFF' && (
          <p className="mt-1 text-sm text-ink-2">
            {brings === null
              ? t.sourceNone
              : fmt(brings.newToday > 0 ? t.sourceBringsNew : t.sourceBrings, {
                  open: brings.openJobs,
                  new: brings.newToday,
                })}
          </p>
        )}
        <p className="mt-1 text-sm text-ink-3">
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
          <ContactList label={settingsText.sourceContact} emails={source.contactEmails} />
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
        />
      )}
    </li>
  );
}
