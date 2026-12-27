import {
  DndContext,
  KeyboardSensor,
  PointerSensor,
  useDraggable,
  useDroppable,
  useSensor,
  useSensors,
} from '@dnd-kit/core';
import type { Application, ApplicationStatus } from '@/api/applications';
import { Icon } from '@/components/ui/Icon';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { Card, type CardProps } from './TrackerCard';

const t = en.applications;

/** The stages side by side, with cards to drag between them. Its own file: a phone never needs the dragging. */
export function Board({
  columns,
  byStatus,
  cardProps,
  onDrop,
}: {
  columns: ApplicationStatus[];
  byStatus: Map<ApplicationStatus, Application[]>;
  cardProps: (a: Application) => CardProps;
  onDrop: (id: string, to: ApplicationStatus) => void;
}) {
  const sensors = useSensors(
    useSensor(PointerSensor, { activationConstraint: { distance: 6 } }),
    useSensor(KeyboardSensor),
  );
  return (
    <DndContext
      sensors={sensors}
      onDragEnd={(e) => {
        if (e.over) onDrop(String(e.active.id), e.over.id as ApplicationStatus);
      }}
    >
      <div className="relative flex snap-x gap-3 overflow-x-auto pb-4">
        {columns.map((status) => (
          <Column key={status} status={status} items={byStatus.get(status) ?? []} cardProps={cardProps} />
        ))}
      </div>
    </DndContext>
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
      <h2
        id={`col-${status}`}
        className="flex items-center justify-between px-2 pt-1 font-sans text-sm font-semibold tracking-normal"
      >
        {t.statuses[status]}
        <span className="text-ink-3 figure">{items.length}</span>
      </h2>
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
