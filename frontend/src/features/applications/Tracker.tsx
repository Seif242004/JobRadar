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
import { useMemo } from 'react';
import { Link } from 'react-router';
import {
  APPLICATION_STATUSES,
  applicationsApi,
  type Application,
  type ApplicationStatus,
} from '@/api/applications';
import type { CursorPage } from '@/api/common';
import { qk } from '@/api/queryKeys';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Icon } from '@/components/ui/Icon';
import { Skeleton } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { messageOf } from '@/lib/http/errors';
import { formatAgeSince } from '@/lib/time';

const t = en.applications;
/** Board columns, in lifecycle order. WITHDRAWN is reachable from the move menu only. */
const COLUMNS: ApplicationStatus[] = [
  'APPROVED',
  'SENT',
  'APPLIED_MANUALLY',
  'REPLIED',
  'INTERVIEW',
  'OFFER',
  'REJECTED',
  'GHOSTED',
];

export function Tracker() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const all = useQuery({
    queryKey: qk.applications.list(),
    queryFn: ({ signal }) => applicationsApi.list({}, signal),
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
    onSettled: () => void queryClient.invalidateQueries({ queryKey: qk.applications.stats }),
  });

  const byStatus = useMemo(() => {
    const map = new Map<ApplicationStatus, Application[]>(COLUMNS.map((c) => [c, []]));
    for (const a of all.data?.items ?? []) map.get(a.status)?.push(a);
    return map;
  }, [all.data]);

  const onDragEnd = (e: DragEndEvent) => {
    const to = e.over?.id as ApplicationStatus | undefined;
    const app = all.data?.items.find((a) => a.id === e.active.id);
    if (to && app && app.status !== to) move.mutate({ id: app.id, status: to });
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
  if (all.isError) return <ErrorState error={all.error} onRetry={() => void all.refetch()} />;
  const tracked = all.data.items.filter((a) => a.status !== 'PROPOSED');
  if (tracked.length === 0) return <EmptyState icon="briefcase" body={t.trackerEmpty} />;

  return (
    <div className="flex flex-col gap-3">
      <p className="text-sm text-ink-3">{t.dragHint}</p>
      <DndContext sensors={sensors} onDragEnd={onDragEnd}>
        <div className="-mx-4 flex snap-x gap-3 overflow-x-auto px-4 pb-4 md:mx-0 md:px-0">
          {COLUMNS.map((status) => (
            <Column
              key={status}
              status={status}
              items={byStatus.get(status) ?? []}
              onMove={(id, s) => move.mutate({ id, status: s })}
            />
          ))}
        </div>
      </DndContext>
    </div>
  );
}

function Column({
  status,
  items,
  onMove,
}: {
  status: ApplicationStatus;
  items: Application[];
  onMove: (id: string, s: ApplicationStatus) => void;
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
        <span className="text-ink-3 tabular">{items.length}</span>
      </h3>
      <ul className="flex min-h-24 flex-col gap-2">
        {items.map((a) => (
          <li key={a.id}>
            <Card app={a} onMove={onMove} />
          </li>
        ))}
      </ul>
    </section>
  );
}

function Card({ app, onMove }: { app: Application; onMove: (id: string, s: ApplicationStatus) => void }) {
  const { attributes, listeners, setNodeRef, transform, isDragging } = useDraggable({ id: app.id });
  const title = app.postingTitle ?? app.postingId;
  return (
    <article
      ref={setNodeRef}
      style={transform ? { transform: `translate3d(${transform.x}px, ${transform.y}px, 0)` } : undefined}
      className={cn(
        'flex flex-col gap-2 rounded-md border border-line bg-surface p-3 text-sm',
        isDragging && 'relative z-10 shadow-[var(--shadow-overlay)]',
      )}
    >
      <div className="flex items-start gap-2">
        <button
          type="button"
          className="-ml-1 mt-0.5 cursor-grab touch-none rounded-xs text-ink-3 hover:text-ink active:cursor-grabbing"
          aria-label={fmt(t.moveCard, { title })}
          {...listeners}
          {...attributes}
        >
          <Icon name="grip" size={16} />
        </button>
        <div className="min-w-0 flex-1">
          <Link to={`/postings/${app.postingId}`} className="font-medium text-ink hover:underline">
            {title}
          </Link>
          <p className="text-ink-2">{app.companyName}</p>
          <p className="text-ink-3">{formatAgeSince(app.updatedAt ?? app.createdAt)}</p>
        </div>
      </div>
      <label className="sr-only" htmlFor={`move-${app.id}`}>
        {fmt(t.moveCard, { title })}
      </label>
      <select
        id={`move-${app.id}`}
        className="h-8 rounded-sm border border-line bg-surface px-2 text-sm text-ink-2"
        value=""
        onChange={(e) => {
          if (e.target.value) onMove(app.id, e.target.value as ApplicationStatus);
        }}
      >
        <option value="">{t.moveTo}</option>
        {APPLICATION_STATUSES.filter((s) => s !== app.status && s !== 'PROPOSED').map((s) => (
          <option key={s} value={s}>
            {t.statuses[s]}
          </option>
        ))}
      </select>
    </article>
  );
}
