import { Icon } from '@/components/ui/Icon';
import { cn } from '@/lib/cn';
import { FILTER_KEYS, type FilterPatch } from './filters';
import { filterQuery, useSavedFilters } from './savedFilters';

/** The searches the person keeps, one tap each; tapping the one in use turns it off. */
export function SavedFilterChips({
  params,
  set,
  className,
}: {
  params: URLSearchParams;
  set: (patch: FilterPatch) => void;
  className?: string;
}) {
  const kept = useSavedFilters();
  const now = filterQuery(params, FILTER_KEYS);
  const none: FilterPatch = Object.fromEntries(FILTER_KEYS.map((k) => [k, undefined]));
  return kept.map((f) => {
    const on = f.query === now;
    return (
      <button
        key={f.query}
        type="button"
        aria-pressed={on}
        title={f.name}
        onClick={() => {
          set(on ? none : { ...none, ...Object.fromEntries(new URLSearchParams(f.query)), band: 'ALL' });
        }}
        className={cn(
          'press inline-flex max-w-60 shrink-0 items-center gap-1.5 rounded-full border px-3.5 text-sm',
          on ? 'border-accent bg-accent-soft text-ink' : 'border-line-strong text-ink-2',
          className,
        )}
      >
        <Icon name="bookmark" size={14} fill="currentColor" className="shrink-0 text-accent-strong" />
        <span className="truncate">{f.name}</span>
      </button>
    );
  });
}
