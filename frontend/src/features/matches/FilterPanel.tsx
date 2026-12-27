import { useEffect, useId, useState } from 'react';
import {
  FIELDS,
  JOB_KINDS,
  REMOTE_POLICIES,
  SENIORITIES,
  type MatchFacets,
  type MatchFilters,
} from '@/api/matching';
import type { Profile } from '@/api/profile';
import { Button } from '@/components/ui/Button';
import { Checkbox, Field, Input, Select, ToggleGroup } from '@/components/ui/Field';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { SavedFilterChips } from './SavedFilterChips';
import { POSTED_DAYS, PRESETS, presetOn, type FilterPatch } from './filters';

const t = en.matches;

/** A text box that writes to the URL a moment after typing stops, not on every key. */
function DebouncedInput({
  value,
  onCommit,
  ...rest
}: {
  value: string;
  onCommit: (value: string) => void;
  id?: string;
  type?: string;
  list?: string;
  placeholder?: string;
}) {
  const [draft, setDraft] = useState(value);
  // The URL can change from elsewhere (Clear filters, the back button): follow it.
  useEffect(() => {
    setDraft(value);
  }, [value]);
  useEffect(() => {
    if (draft === value) return;
    const timer = setTimeout(() => {
      onCommit(draft);
    }, 350);
    return () => {
      clearTimeout(timer);
    };
    // onCommit is a fresh closure each render; the draft is what matters.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [draft]);
  return (
    <Input
      {...rest}
      value={draft}
      onChange={(e) => {
        setDraft(e.target.value);
      }}
    />
  );
}

/**
 * Options to show for one facet: those with at least one match, plus any already chosen, so a
 * student never sees a "Lead" chip that can only empty the list. Everything shows until counts load.
 */
function shown<T extends string>(all: readonly T[], counts: Record<string, number> | undefined, chosen: T[]) {
  if (!counts) return all;
  return all.filter((o) => (counts[o] ?? 0) > 0 || chosen.includes(o));
}

function counted(label: string, n: number | undefined) {
  return n === undefined ? label : fmt(t.counted, { label, n });
}

export function FilterPanel({
  filters,
  params,
  facets,
  tracks,
  set,
  clear,
  active,
  searchesAll = false,
  inSheet = false,
  className,
}: {
  filters: MatchFilters;
  params: URLSearchParams;
  facets: MatchFacets | undefined;
  tracks: Profile['tracks'] | undefined;
  set: (patch: FilterPatch) => void;
  clear: () => void;
  active: number;
  /** The server looks through the whole posting, not only its title and company. */
  searchesAll?: boolean;
  /** On a phone the search box and the quick picks sit above the list already. */
  inSheet?: boolean;
  className?: string;
}) {
  const id = useId();
  const kinds = filters.kind ?? [];
  const levels = filters.seniority ?? [];
  const fields = filters.field ?? [];
  const remote = filters.remote ?? [];
  const country = filters.country?.[0] ?? '';
  const countries = Object.entries(facets?.countries ?? {}).sort((a, b) => b[1] - a[1]);
  if (country && !countries.some(([c]) => c === country)) countries.push([country, 0]);
  const companies = Object.keys(facets?.companies ?? {}).sort();
  const csv = (values: string[]) => values.join(',') || undefined;

  return (
    <form
      aria-label={t.filters}
      className={cn('flex flex-col gap-5', className)}
      onSubmit={(e) => {
        e.preventDefault();
      }}
    >
      {!inSheet && (
        <>
          <fieldset className="flex flex-col gap-1.5">
            <legend className="mb-1.5 text-sm font-medium text-ink">{t.quickPicks}</legend>
            <div className="flex flex-wrap gap-2">
              <SavedFilterChips params={params} set={set} className="min-h-9 pointer-coarse:min-h-11" />
              {PRESETS.map((p) => {
                const on = presetOn(params, p.patch);
                return (
                  <button
                    key={p.id}
                    type="button"
                    aria-pressed={on}
                    onClick={() => {
                      const off = Object.fromEntries(Object.keys(p.patch).map((k) => [k, undefined]));
                      set(on ? off : { ...p.patch, band: 'ALL' });
                    }}
                    className={cn(
                      'min-h-9 rounded-full border px-3 py-1 pointer-coarse:min-h-11 text-left text-sm transition-colors duration-[var(--duration-fast)]',
                      on
                        ? 'border-accent bg-accent-soft text-ink'
                        : 'border-line-strong text-ink-2 hover:border-ink-3 hover:text-ink',
                    )}
                  >
                    {t.presets[p.id]}
                  </button>
                );
              })}
            </div>
          </fieldset>

          <Field label={t.search} hint={searchesAll ? t.searchAllHint : t.searchHint}>
            <DebouncedInput
              type="search"
              value={filters.q ?? ''}
              onCommit={(q) => {
                set({ q: q.trim() || undefined });
              }}
            />
          </Field>
        </>
      )}

      <ToggleGroup
        label={t.kind}
        options={shown(JOB_KINDS, facets?.kinds, kinds)}
        value={kinds}
        onChange={(v) => {
          set({ kind: csv(v) });
        }}
        labelOf={(o) => counted(en.kinds[o] ?? o, facets?.kinds[o])}
      />

      <ToggleGroup
        label={t.seniority}
        options={shown(SENIORITIES, facets?.seniorities, levels)}
        value={levels}
        onChange={(v) => {
          set({ level: csv(v) });
        }}
        labelOf={(o) => counted(en.seniorities[o] ?? o, facets?.seniorities[o])}
      />

      <div className="flex flex-col gap-2">
        <Field label={t.country}>
          <Select
            value={country}
            onChange={(e) => {
              set({
                country: e.target.value || undefined,
                anywhere: e.target.value ? (params.get('anywhere') ?? undefined) : undefined,
              });
            }}
          >
            <option value="">{t.anyCountry}</option>
            {countries.map(([c, n]) => (
              <option key={c} value={c}>
                {counted(c, facets ? n : undefined)}
              </option>
            ))}
          </Select>
        </Field>
        {country && (
          <Checkbox
            label={t.alsoRemote}
            checked={filters.remoteAnywhere ?? false}
            onChange={(e) => {
              set({ anywhere: e.target.checked ? '1' : undefined });
            }}
          />
        )}
      </div>

      <ToggleGroup
        label={t.remote}
        options={REMOTE_POLICIES}
        value={remote}
        onChange={(v) => {
          set({ remote: csv(v) });
        }}
        labelOf={(o) => counted(en.remote[o], facets?.remote[o])}
      />

      <ToggleGroup
        label={t.field}
        options={shown(FIELDS, facets?.fields, fields)}
        value={fields}
        onChange={(v) => {
          set({ field: csv(v) });
        }}
        labelOf={(o) => counted(en.fields[o] ?? o, facets?.fields[o])}
      />

      <Field label={t.posted}>
        <Select
          value={filters.postedWithinDays ? String(filters.postedWithinDays) : ''}
          onChange={(e) => {
            set({ days: e.target.value || undefined });
          }}
        >
          <option value="">{t.postedAny}</option>
          {POSTED_DAYS.map((d) => (
            <option key={d} value={d}>
              {t.postedWithin[d]}
            </option>
          ))}
        </Select>
      </Field>

      <Field label={t.company}>
        <DebouncedInput
          list={`${id}-companies`}
          value={filters.company ?? ''}
          onCommit={(company) => {
            set({ company: company.trim() || undefined });
          }}
        />
      </Field>
      <datalist id={`${id}-companies`}>
        {companies.map((c) => (
          <option key={c} value={c} />
        ))}
      </datalist>

      <div className="flex flex-col gap-3">
        <Checkbox
          label={counted(t.openToStudents, facets?.forStudents)}
          description={t.openToStudentsHint}
          checked={filters.students ?? false}
          onChange={(e) => {
            set({ students: e.target.checked ? '1' : undefined });
          }}
        />
        <Checkbox
          label={counted(t.withSalary, facets?.withSalary)}
          description={t.withSalaryHint}
          checked={filters.salary ?? false}
          onChange={(e) => {
            set({ salary: e.target.checked ? '1' : undefined });
          }}
        />
      </div>

      {tracks && tracks.length > 0 && (
        <Field label={t.track}>
          <Select
            value={filters.trackId ?? ''}
            onChange={(e) => {
              set({ track: e.target.value || undefined });
            }}
          >
            <option value="">{t.anyTrack}</option>
            {tracks.map((tr) => (
              <option key={tr.id} value={tr.id}>
                {tr.name}
              </option>
            ))}
          </Select>
        </Field>
      )}

      {active > 0 && (
        <Button size="sm" variant="ghost" onClick={clear}>
          {t.clearFilters}
        </Button>
      )}
    </form>
  );
}
