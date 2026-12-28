import { useId, useState } from 'react';
import { en } from '@/i18n/en';
import { cn } from '@/lib/cn';

export interface BarDatum {
  key: string;
  label: string;
  value: number;
  /** Optional subset of value drawn inside the bar (e.g. responses within applications). */
  part?: number;
}

interface BarChartProps {
  data: BarDatum[];
  valueLabel: string;
  partLabel?: string;
  format?: (n: number) => string;
  height?: number;
  className?: string;
}

/**
 * A single-axis column chart in theme tokens: one hue (accent) for the measure, a recessive
 * neutral for the whole when a part is shown. Thin columns with a 2px gap, 4px rounded tops,
 * a hover/focus tooltip per column, a legend when there are two measures, and a table view.
 */
export function BarChart({
  data,
  valueLabel,
  partLabel,
  format = String,
  height = 176,
  className,
}: BarChartProps) {
  const id = useId();
  const [active, setActive] = useState<string | null>(null);
  const [showTable, setShowTable] = useState(false);
  const max = Math.max(1, ...data.map((d) => d.value));
  const hasPart = partLabel !== undefined;
  // Six labels at most; each one may spill into the blank cells after it, so none needs cutting.
  const labelEvery = Math.ceil(data.length / 6);

  return (
    <figure className={cn('flex flex-col gap-3', className)}>
      <div
        className="relative mt-3 flex items-end gap-0.5"
        style={{ height }}
        onMouseLeave={() => setActive(null)}
      >
        {/* recessive gridlines at 50% and 100% of max */}
        <div
          aria-hidden
          className="pointer-events-none absolute inset-x-0 top-0 border-t border-dashed border-line"
        />
        <div
          aria-hidden
          className="pointer-events-none absolute inset-x-0 top-1/2 border-t border-dashed border-line"
        />
        <span aria-hidden className="absolute right-0 -top-5 text-xs text-ink-3 figure">
          {format(max)}
        </span>
        {data.map((d) => {
          const on = active === d.key;
          return (
            <button
              key={d.key}
              type="button"
              aria-describedby={on ? `${id}-tip` : undefined}
              aria-label={`${d.label}: ${valueLabel} ${format(d.value)}${hasPart ? `, ${partLabel} ${format(d.part ?? 0)}` : ''}`}
              onMouseEnter={() => setActive(d.key)}
              onFocus={() => setActive(d.key)}
              onBlur={() => setActive(null)}
              className="group relative flex h-full min-w-0 flex-1 items-end rounded-xs"
            >
              <span
                className={cn(
                  'relative block w-full rounded-t-xs',
                  hasPart ? 'bg-line-strong' : 'bg-accent',
                  on && 'opacity-80',
                )}
                style={{ height: `${(d.value / max) * 100}%`, minHeight: d.value > 0 ? 2 : 0 }}
              >
                {hasPart && (
                  <span
                    className="absolute inset-x-0 bottom-0 rounded-t-xs bg-accent"
                    style={{ height: `${d.value ? ((d.part ?? 0) / d.value) * 100 : 0}%` }}
                  />
                )}
              </span>
              {on && (
                <span
                  id={`${id}-tip`}
                  role="tooltip"
                  className="pointer-events-none absolute bottom-full left-1/2 z-10 mb-2 -translate-x-1/2 rounded-sm border border-line-strong bg-surface px-2.5 py-1.5 text-left text-xs whitespace-nowrap text-ink shadow-[var(--shadow-overlay)]"
                >
                  <span className="block font-medium">{d.label}</span>
                  <span className="block text-ink-2 figure">
                    {valueLabel}: {format(d.value)}
                  </span>
                  {hasPart && (
                    <span className="block text-ink-2 figure">
                      {partLabel}: {format(d.part ?? 0)}
                    </span>
                  )}
                </span>
              )}
            </button>
          );
        })}
      </div>
      <div aria-hidden className="flex gap-0.5 border-t border-line pt-1">
        {data.map((d, i) => (
          <span
            key={d.key}
            className="min-w-0 flex-1 overflow-visible text-left text-xs whitespace-nowrap text-ink-3"
          >
            {i % labelEvery === 0 ? d.label : ''}
          </span>
        ))}
      </div>
      <figcaption className="flex flex-wrap items-center gap-x-5 gap-y-1 text-sm text-ink-2">
        {hasPart && (
          <>
            <span className="flex items-center gap-2">
              <span aria-hidden className="size-3 rounded-xs bg-line-strong" />
              {valueLabel}
            </span>
            <span className="flex items-center gap-2">
              <span aria-hidden className="size-3 rounded-xs bg-accent" />
              {partLabel}
            </span>
          </>
        )}
        <button
          type="button"
          className="ml-auto -my-2 py-2 text-sm font-medium text-accent-strong hover:underline pointer-coarse:min-h-11"
          aria-expanded={showTable}
          onClick={() => setShowTable((s) => !s)}
        >
          {showTable ? en.app.hideTable : en.app.showTable}
        </button>
      </figcaption>
      {showTable && (
        <table className="w-full text-sm">
          <thead>
            <tr className="border-b border-line text-left text-ink-2">
              <th className="py-1 font-medium" scope="col" />
              <th className="py-1 text-right font-medium" scope="col">
                {valueLabel}
              </th>
              {hasPart && (
                <th className="py-1 text-right font-medium" scope="col">
                  {partLabel}
                </th>
              )}
            </tr>
          </thead>
          <tbody>
            {data.map((d) => (
              <tr key={d.key} className="border-b border-line">
                <th scope="row" className="py-1 text-left font-normal text-ink-2">
                  {d.label}
                </th>
                <td className="py-1 text-right figure">{format(d.value)}</td>
                {hasPart && <td className="py-1 text-right figure">{format(d.part ?? 0)}</td>}
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </figure>
  );
}
