import type { Profile } from '@/api/profile';
import type { MatchFilters } from '@/api/matching';
import { Icon } from '@/components/ui/Icon';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { chipsOf } from './filterChips';
import { FILTER_KEYS, type FilterPatch } from './filters';
import { filterQuery, forgetFilter, saveFilter, useSavedFilters } from './savedFilters';

const t = en.matches;

/** What narrows the list, above it, each with its own way out: no opening the filters to see or drop one. */
export function ActiveFilters({
  filters,
  tracks,
  params,
  set,
  clear,
}: {
  filters: MatchFilters;
  tracks: Profile['tracks'] | undefined;
  params: URLSearchParams;
  set: (patch: FilterPatch) => void;
  clear: () => void;
}) {
  const chips = chipsOf(filters, tracks);
  const kept = useSavedFilters();
  const toast = useToast();
  const query = filterQuery(params, FILTER_KEYS);
  const isKept = kept.some((f) => f.query === query);
  if (chips.length === 0) return null;
  return (
    <div role="group" aria-label={t.activeFilters} className="mb-3 flex flex-wrap items-center gap-2">
      {chips.map((c) => (
        <button
          key={c.key}
          type="button"
          aria-label={fmt(t.removeFilter, { label: c.label })}
          onClick={() => {
            set(c.off);
          }}
          className="press inline-flex min-h-8 max-w-full items-center gap-1.5 rounded-full border border-accent bg-accent-soft py-1 pr-2.5 pl-3 text-sm text-ink pointer-coarse:min-h-10"
        >
          <span className="truncate">{c.label}</span>
          <Icon name="x" size={14} className="shrink-0 text-ink-2" />
        </button>
      ))}
      {chips.length > 1 && (
        <button
          type="button"
          onClick={clear}
          className="press inline-flex min-h-8 items-center px-2 text-sm font-medium text-accent-strong hover:underline pointer-coarse:min-h-10"
        >
          {t.clearFilters}
        </button>
      )}
      <button
        type="button"
        onClick={() => {
          if (isKept) {
            forgetFilter(query);
            toast.show(t.forgotFilter, 'info', { durationMs: 2500 });
          } else {
            saveFilter({ name: chips.map((c) => c.label).join(' · '), query });
            toast.show(t.keptFilter, 'success', { durationMs: 2500 });
          }
        }}
        className="press inline-flex min-h-8 items-center gap-1.5 px-2 text-sm font-medium text-accent-strong hover:underline pointer-coarse:min-h-10"
      >
        <Icon name="bookmark" size={14} fill={isKept ? 'currentColor' : 'none'} />
        {isKept ? t.forgetFilter : t.keepFilter}
      </button>
    </div>
  );
}
