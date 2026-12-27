import { useLayoutEffect, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import { cn } from '@/lib/cn';

interface Tab<T extends string> {
  id: T;
  label: ReactNode;
  count?: number | undefined;
  /** A coloured mark before the label (band colour). */
  mark?: string | undefined;
}

interface TabsProps<T extends string> {
  tabs: Tab<T>[];
  value: T;
  onChange: (id: T) => void;
  label: string;
  idPrefix: string;
  className?: string;
}

/**
 * WAI-ARIA tabs with automatic activation: arrow keys move and select, Home/End jump.
 * Panels use id `${idPrefix}-panel` and are labelled by the selected tab.
 */
export function Tabs<T extends string>({ tabs, value, onChange, label, idPrefix, className }: TabsProps<T>) {
  const refs = useRef<(HTMLButtonElement | null)[]>([]);
  // Tap pill glide: one underline measured from the selected tab slides between tabs.
  const [glide, setGlide] = useState<{ x: number; w: number } | null>(null);
  const selectedIndex = tabs.findIndex((t) => t.id === value);
  const labels = tabs.map((t) => `${t.id}:${t.count ?? ''}`).join('|');
  useLayoutEffect(() => {
    const el = refs.current[selectedIndex];
    if (!el) return;
    const measure = () => {
      setGlide({ x: el.offsetLeft, w: el.offsetWidth });
    };
    measure();
    if (typeof ResizeObserver === 'undefined') return;
    const ro = new ResizeObserver(measure);
    ro.observe(el);
    return () => {
      ro.disconnect();
    };
  }, [selectedIndex, labels]);
  // Opened on a tab that sits past the edge (a link to Stats on a phone): bring it into view. Sideways
  // only, so the page itself never moves.
  const strip = useRef<HTMLDivElement>(null);
  useLayoutEffect(() => {
    const row = strip.current;
    const el = refs.current[selectedIndex];
    if (!row || !el || row.scrollWidth <= row.clientWidth) return;
    const right = el.offsetLeft + el.offsetWidth;
    if (el.offsetLeft < row.scrollLeft) row.scrollLeft = el.offsetLeft;
    else if (right > row.scrollLeft + row.clientWidth) row.scrollLeft = right - row.clientWidth;
  }, [selectedIndex, labels]);
  const onKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
    const index = tabs.findIndex((t) => t.id === value);
    let next = index;
    if (e.key === 'ArrowRight') next = (index + 1) % tabs.length;
    else if (e.key === 'ArrowLeft') next = (index - 1 + tabs.length) % tabs.length;
    else if (e.key === 'Home') next = 0;
    else if (e.key === 'End') next = tabs.length - 1;
    else return;
    e.preventDefault();
    const tab = tabs[next];
    if (tab) {
      onChange(tab.id);
      refs.current[next]?.focus();
      refs.current[next]?.scrollIntoView({ block: 'nearest', inline: 'nearest' });
    }
  };
  return (
    <div
      ref={strip}
      role="tablist"
      aria-label={label}
      onKeyDown={onKeyDown}
      className={cn('scrollbar-none relative flex overflow-x-auto border-b border-line sm:gap-1', className)}
    >
      {glide && (
        <span
          aria-hidden
          className="tab-glide"
          style={{ width: glide.w, transform: `translateX(${glide.x}px)` }}
        />
      )}
      {tabs.map((t, i) => {
        const selected = t.id === value;
        return (
          <button
            key={t.id}
            ref={(el) => {
              refs.current[i] = el;
            }}
            id={`${idPrefix}-tab-${t.id}`}
            role="tab"
            type="button"
            aria-selected={selected}
            aria-controls={`${idPrefix}-panel`}
            tabIndex={selected ? 0 : -1}
            onClick={(e) => {
              onChange(t.id);
              e.currentTarget.scrollIntoView({ block: 'nearest', inline: 'nearest' });
            }}
            className={cn(
              'inline-flex h-11 shrink-0 items-center justify-center gap-1 px-1 max-sm:grow text-[0.8125rem] font-medium sm:text-sm transition-colors sm:gap-2 sm:px-3 duration-[var(--duration-fast)]',
              selected ? 'text-ink' : 'text-ink-3 hover:text-ink',
              // Before the first measure, the selected tab still shows its underline.
              selected && !glide && 'shadow-[inset_0_-2px_0_var(--accent)]',
            )}
          >
            {t.mark && (
              <span
                aria-hidden
                className="size-2 rounded-full max-sm:hidden"
                style={{ background: t.mark }}
              />
            )}
            <span>{t.label}</span>
            {t.count !== undefined && <span className="text-xs text-ink-3 tabular-nums">{t.count}</span>}
          </button>
        );
      })}
    </div>
  );
}
