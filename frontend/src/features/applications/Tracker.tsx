import {
  DndContext,
  KeyboardSensor,
  PointerSensor,
  useDraggable,
  useDroppable,
  useSensor,
  useSensors,
  type DragEndEvent,
} from '@dnd-kit/core';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useDeferredValue, useMemo, useState, type ReactNode } from 'react';
import { Link } from 'react-router';
import { applicationsApi, nextStatuses, type Application, type ApplicationStatus } from '@/api/applications';
import { labelOf, type CursorPage } from '@/api/common';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { ExpandingSearch } from '@/components/ui/Craft';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Icon } from '@/components/ui/Icon';
import { Joined } from '@/components/ui/Joined';
import { Skeleton } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { messageOf } from '@/lib/http/errors';
import { formatAgeSince } from '@/lib/time';
import { useMediaQuery } from '@/lib/useMediaQuery';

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
  const all = useQuery({
    queryKey: qk.applications.list(),
    queryFn: ({ signal }) => applicationsApi.listAll(signal),
  });
  const sensors = useSensors(
    useSensor(PointerSensor, { activationConstraint: { distance: 6 } }),
    useSensor(KeyboardSensor),
  );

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
    onSuccess: (_a, { status }) => toast.show(fmt(t.moved, { status: t.statuses[status] }), 'success'),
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

  const onDragEnd = (e: DragEndEvent) => {
    const to = e.over?.id as ApplicationStatus | undefined;
    const app = all.data?.items.find((a) => a.id === e.active.id);
    if (!to || !app || app.status === to) return;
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

  const none = q !== '' && [...byStatus.values()].every((items) => items.length === 0);
  const find = (
    <>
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
          <h3
            id={`col-${status}`}
            className="mb-2 flex items-baseline gap-2 font-sans text-base font-semibold tracking-normal"
          >
            {t.statuses[status]}
            <span className="figure text-xs text-ink-3">{items.length}</span>
          </h3>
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
        {!none && <p className="text-sm text-ink-3">{t.stageHint}</p>}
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
      <p className="text-sm text-ink-3">{t.dragHint}</p>
      <DndContext sensors={sensors} onDragEnd={onDragEnd}>
        <div className="relative flex snap-x gap-3 overflow-x-auto pb-4">
          {COLUMNS.map((status) => (
            <Column key={status} status={status} items={byStatus.get(status) ?? []} cardProps={cardProps} />
          ))}
        </div>
      </DndContext>
    </div>
  );
}

function Column({
  status,
  items,
  cardProps,
}: {
  status: ApplicationStatus;
  items: Application[];
  cardProps: (a: Application) => CardProps;
}) {
  const { setNodeRef, isOver } = useDroppable({ id: status });
  return (
    <section
      ref={setNodeRef}
      aria-labelledby={`col-${status}`}
      className={cn(
        'flex w-64 shrink-0 snap-start flex-col gap-2 rounded-lg border bg-raised p-2 transition-colors duration-[var(--duration-fast)]',
        isOver ? 'border-accent' : 'border-line',
      )}
      data-testid={`column-${status}`}
    >
      <h3
        id={`col-${status}`}
        className="flex items-center justify-between px-2 pt-1 font-sans text-sm font-semibold tracking-normal"
      >
        {t.statuses[status]}
        <span className="text-ink-3 figure">{items.length}</span>
      </h3>
      <ul className="flex min-h-24 flex-col gap-2">
        {items.map((a) => (
          <li key={a.id}>
            <DraggableCard {...cardProps(a)} />
          </li>
        ))}
      </ul>
    </section>
  );
}

interface CardProps {
  app: Application;
  onMove: (id: string, s: ApplicationStatus) => void;
  onRetry: (id: string) => void;
  retrying: boolean;
}

/** A board card: the same card with a grip to drag it by. */
function DraggableCard(props: CardProps) {
  const { app } = props;
  const { attributes, listeners, setNodeRef, transform, isDragging } = useDraggable({ id: app.id });
  return (
    <div
      ref={setNodeRef}
      style={transform ? { transform: `translate3d(${transform.x}px, ${transform.y}px, 0)` } : undefined}
      className={cn('rounded-md', isDragging && 'relative z-10 shadow-[var(--shadow-overlay)]')}
    >
      <Card
        {...props}
        grip={
          <button
            type="button"
            className="-ml-1 mt-0.5 cursor-grab touch-none rounded-xs text-ink-3 hover:text-ink active:cursor-grabbing"
            aria-label={fmt(t.moveCard, { title: app.postingTitle ?? app.postingId })}
            {...listeners}
            {...attributes}
          >
            <Icon name="grip" size={16} />
          </button>
        }
      />
    </div>
  );
}

function Card({ app, onMove, onRetry, retrying, grip }: CardProps & { grip?: ReactNode }) {
  const title = app.postingTitle ?? app.postingId;
  const moves = nextStatuses(app);
  const applyUrl = app.applyUrl ?? (app.channel !== 'EMAIL' ? app.target : null);
  const sendProblem =
    app.status === 'APPROVED' && (app.sendState === 'FAILED' || app.sendState === 'UNCERTAIN');
  const age = formatAgeSince(app.updatedAt ?? app.createdAt);
  // On the phone's list the stage menu sits beside the job, so more of them fit on a screen.
  const move = moves.length > 0 && (
    <>
      <label className="sr-only" htmlFor={`move-${app.id}`}>
        {fmt(t.moveCard, { title })}
      </label>
      <select
        id={`move-${app.id}`}
        className={cn(
          'h-8 rounded-sm border border-line bg-surface px-2 text-sm text-ink-2 pointer-coarse:h-11 pointer-coarse:text-base',
          !grip && 'w-28 shrink-0',
        )}
        value=""
        onChange={(e) => {
          if (e.target.value) onMove(app.id, e.target.value as ApplicationStatus);
        }}
      >
        <option value="">{t.moveTo}</option>
        {moves.map((s) => (
          <option key={s} value={s}>
            {s === 'SENT' ? t.confirmSent : t.statuses[s]}
          </option>
        ))}
      </select>
    </>
  );
  return (
    <article className="flex flex-col gap-2 rounded-md border border-line bg-surface p-3 text-sm">
      <div className={cn('flex gap-2', grip ? 'items-start' : 'items-center')}>
        {grip}
        <div className="min-w-0 flex-1">
          <Link
            to={`/postings/${app.postingId}`}
            dir="auto"
            className="block font-medium text-ink hover:underline"
          >
            {title}
          </Link>
          {grip ? (
            <>
              <p className="text-ink-2">{app.companyName}</p>
              <p className="text-ink-3">{age}</p>
            </>
          ) : (
            <p className="truncate text-ink-2">
              <Joined parts={[app.companyName, age]} />
            </p>
          )}
        </div>
        {!grip && move}
      </div>
      {app.status === 'APPROVED' && app.sendState && app.sendState !== 'SENT' && (
        <p className={cn('text-sm', sendProblem ? 'text-warm' : 'text-ink-2')}>
          {labelOf(t.sendStates, app.sendState)}
          {app.sendState === 'FAILED' && app.lastSendError && (
            <span className="block text-ink-3">{app.lastSendError}</span>
          )}
        </p>
      )}
      {app.status === 'APPROVED' && app.sendState === 'FAILED' && (
        <Button size="sm" icon="send" loading={retrying} onClick={() => onRetry(app.id)}>
          {t.retrySend}
        </Button>
      )}
      {app.status === 'APPROVED' && app.sendState === 'UNCERTAIN' && (
        <Button size="sm" icon="check" onClick={() => onMove(app.id, 'SENT')}>
          {t.confirmSent}
        </Button>
      )}
      {app.status === 'APPROVED' && app.channel !== 'EMAIL' && applyUrl && (
        <a
          href={applyUrl}
          target="_blank"
          rel="noopener noreferrer"
          className="inline-flex items-center gap-1 font-medium text-accent-strong hover:underline"
        >
          {t.applyNow}
          <Icon name="external" size={12} />
        </a>
      )}
      {grip && move}
    </article>
  );
}
