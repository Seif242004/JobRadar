import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { lazy, Suspense, useDeferredValue, useMemo, useState } from 'react';
import { applicationsApi, nextStatuses, type Application, type ApplicationStatus } from '@/api/applications';
import { labelOf, type CursorPage } from '@/api/common';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { ExpandingSearch } from '@/components/ui/Craft';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Icon } from '@/components/ui/Icon';
import { Skeleton } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { applicationsCsv, saveFile } from '@/features/settings/exportData';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';
import { useMediaQuery } from '@/lib/useMediaQuery';
import { NextInterview } from './NextInterview';
import { Card, type CardProps } from './TrackerCard';
import { useUndoMove } from './useUndoMove';

const Board = lazy(() => import('./Board').then((m) => ({ default: m.Board })));

const t = en.applications;
/**
 * Board columns, in lifecycle order. Cards move only along the server's state machine: approving and
 * sending happen in the review queue.
 */
const COLUMNS: ApplicationStatus[] = [
  'APPROVED',
  'SENT',
  'APPLIED_MANUALLY',
  'REPLIED',
  'INTERVIEW',
  'OFFER',
  'REJECTED',
  'GHOSTED',
  'WITHDRAWN',
];

/** On a phone the stages stack, the ones that need the person first. */
const STAGES: ApplicationStatus[] = [
  'OFFER',
  'INTERVIEW',
  'REPLIED',
  'APPROVED',
  'SENT',
  'APPLIED_MANUALLY',
  'GHOSTED',
  'REJECTED',
  'WITHDRAWN',
];

/** Over, one way or another: a phone folds these away under the ones still running. */
const FINISHED: ReadonlySet<ApplicationStatus> = new Set(['GHOSTED', 'REJECTED', 'WITHDRAWN']);
/** Fewer than this fit on a screen or two; a search box would only take room. */
const SEARCH_FROM = 8;

export function Tracker() {
  const [search, setSearch] = useState('');
  const q = useDeferredValue(search.trim().toLowerCase());
  // Eight columns side by side only make sense with room for a few of them.
  const board = useMediaQuery('(min-width: 48rem)');
  const queryClient = useQueryClient();
  const toast = useToast();
  const undoMove = useUndoMove();
  const all = useQuery({
    queryKey: qk.applications.list(),
    queryFn: ({ signal }) => applicationsApi.listAll(signal),
  });

  const move = useMutation({
    mutationFn: ({ id, status }: { id: string; status: ApplicationStatus }) =>
      applicationsApi.setStatus(id, status),
    // The card jumps columns immediately; a failure puts it back.
    onMutate: async ({ id, status }) => {
      await queryClient.cancelQueries({ queryKey: qk.applications.list() });
      const previous = queryClient.getQueryData<CursorPage<Application>>(qk.applications.list());
      queryClient.setQueryData<CursorPage<Application>>(qk.applications.list(), (old) =>
        old ? { ...old, items: old.items.map((a) => (a.id === id ? { ...a, status } : a)) } : old,
      );
      return { previous };
    },
    onError: (e, _v, ctx) => {
      if (ctx?.previous) queryClient.setQueryData(qk.applications.list(), ctx.previous);
      toast.show(messageOf(e), 'error');
    },
    onSuccess: (app, { status }) =>
      toast.show(fmt(t.moved, { status: t.statuses[status] }), 'success', undoMove.action(app)),
    onSettled: () => void queryClient.invalidateQueries({ queryKey: qk.applications.all }),
  });
  // A failed email send is retried by approving again; the user clicks it, nothing retries by itself.
  const retry = useMutation({
    mutationFn: (id: string) => applicationsApi.approve(id),
    onSuccess: (a) =>
      toast.show(
        a.sendState === 'SENT' || a.status === 'SENT'
          ? fmt(t.moved, { status: t.statuses.SENT })
          : (labelOf(t.sendStates, a.sendState ?? '') ?? a.detail ?? t.statuses[a.status]),
        a.sendState === 'FAILED' ? 'error' : 'success',
      ),
    onError: (e) => toast.show(messageOf(e), 'error'),
    onSettled: () => void queryClient.invalidateQueries({ queryKey: qk.applications.all }),
  });

  const byStatus = useMemo(() => {
    const map = new Map<ApplicationStatus, Application[]>(COLUMNS.map((c) => [c, []]));
    for (const a of all.data?.items ?? [])
      if (!q || `${a.postingTitle ?? ''} ${a.companyName ?? ''}`.toLowerCase().includes(q))
        map.get(a.status)?.push(a);
    return map;
  }, [all.data, q]);

  const onDrop = (id: string, to: ApplicationStatus) => {
    const app = all.data?.items.find((a) => a.id === id);
    if (!app || app.status === to) return;
    if (nextStatuses(app).includes(to)) move.mutate({ id: app.id, status: to });
    else
      toast.show(
        fmt(t.cannotMove, { title: app.postingTitle ?? app.postingId, status: t.statuses[to] }),
        'error',
      );
  };

  if (all.isPending) {
    return (
      <div className="flex gap-4 overflow-hidden">
        {COLUMNS.slice(0, 4).map((c) => (
          <Skeleton key={c} className="h-64 w-64 shrink-0" />
        ))}
      </div>
    );
  }
  if (all.isError && !all.data) return <ErrorState error={all.error} onRetry={() => void all.refetch()} />;
  const tracked = all.data.items.filter((a) => a.status !== 'PROPOSED');
  if (tracked.length === 0) return <EmptyState icon="briefcase" body={t.trackerEmpty} />;

  const cardProps = (a: Application): CardProps => ({
    app: a,
    onMove: (id, s) => move.mutate({ id, status: s }),
    onRetry: (id) => retry.mutate(id),
    retrying: retry.isPending && retry.variables === a.id,
  });

  const hintAndTable = (hint: string) => (
    <div className="flex flex-wrap items-center justify-between gap-2">
      <p className="text-sm text-ink-3">{hint}</p>
      <Button
        size="sm"
        variant="ghost"
        icon="download"
        onClick={() => {
          const day = new Date().toISOString().slice(0, 10);
          saveFile(`jobradar-applications-${day}.csv`, applicationsCsv(tracked), 'text/csv');
        }}
      >
        {t.asSpreadsheet}
      </Button>
    </div>
  );
  const none = q !== '' && [...byStatus.values()].every((items) => items.length === 0);
  const find = (
    <>
      <NextInterview applications={tracked} />
      {tracked.length >= SEARCH_FROM && (
        <ExpandingSearch
          alwaysOpen
          label={t.search}
          value={search}
          onCommit={setSearch}
          className={board ? 'max-w-sm' : undefined}
        />
      )}
      {none && <p className="text-ink-2">{fmt(t.searchNone, { q: search.trim() })}</p>}
    </>
  );

  if (!board) {
    const stage = (status: ApplicationStatus) => {
      const items = byStatus.get(status) ?? [];
      if (items.length === 0) return null;
      return (
        <section key={status} aria-labelledby={`col-${status}`} data-testid={`column-${status}`}>
          <h2
            id={`col-${status}`}
            className="mb-2 flex items-baseline gap-2 font-sans text-base font-semibold tracking-normal"
          >
            {t.statuses[status]}
            <span className="figure text-xs text-ink-3">{items.length}</span>
          </h2>
          <ul className="flex flex-col gap-2">
            {items.map((a) => (
              <li key={a.id}>
                <Card {...cardProps(a)} />
              </li>
            ))}
          </ul>
        </section>
      );
    };
    const finished = STAGES.filter((s) => FINISHED.has(s));
    const over = finished.reduce((n, s) => n + (byStatus.get(s)?.length ?? 0), 0);
    const running = STAGES.filter((s) => !FINISHED.has(s));
    const allOver = running.every((s) => !byStatus.get(s)?.length);
    return (
      <div className="flex flex-col gap-6">
        {find}
        {!none && hintAndTable(t.stageHint)}
        {running.map(stage)}
        {over > 0 && (
          // Open while it holds the only results, so a search never ends on a closed drawer.
          <details key={String(allOver || q !== '')} open={allOver || q !== ''} className="group">
            <summary className="flex min-h-11 cursor-pointer list-none items-center gap-2 border-t border-line pt-2 font-medium text-ink-2 [&::-webkit-details-marker]:hidden">
              <Icon name="chevronRight" size={16} className="transition-transform group-open:rotate-90" />
              {fmt(t.finishedCount, { n: over })}
            </summary>
            <div className="flex flex-col gap-6 pt-3">{finished.map(stage)}</div>
          </details>
        )}
      </div>
    );
  }

  return (
    <div className="flex min-w-0 flex-col gap-3">
      {find}
      {hintAndTable(t.dragHint)}
      <Suspense fallback={<Skeleton className="h-64" />}>
        <Board columns={COLUMNS} byStatus={byStatus} cardProps={cardProps} onDrop={onDrop} />
      </Suspense>
    </div>
  );
}
