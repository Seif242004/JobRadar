import { useEffect, useId, useLayoutEffect, useRef, useState, type ReactNode } from 'react';
import { en } from '@/i18n/en';
import { cn } from '@/lib/cn';
import { useHoldToConfirm } from '@/lib/motion';
import { useMediaQuery } from '@/lib/useMediaQuery';
import { Dialog } from './Dialog';
import { Icon, type IconName } from './Icon';

/**
 * Crossfade icons with blur: `off` shows while `on` is false, `on` while it is true. Both sit in one
 * grid cell so the swap never shifts the layout.
 */
export function SwapIcon({
  on,
  off,
  onIcon,
  size = 16,
}: {
  on: boolean;
  off: IconName;
  onIcon: IconName;
  size?: number;
}) {
  return (
    <span aria-hidden className="swap-icon" data-on={on}>
      <Icon name={off} size={size} />
      <Icon name={onIcon} size={size} />
    </span>
  );
}

/** Liquid save mark: a bookmark outline that fills from the bottom when saved. */
export function LiquidMark({ on, size = 16 }: { on: boolean; size?: number }) {
  return (
    <span aria-hidden className="liquid relative inline-grid" data-on={on}>
      <Icon name="bookmark" size={size} style={{ gridArea: '1 / 1' }} />
      <span className="liquid-fill text-accent" style={{ gridArea: '1 / 1' }}>
        <Icon name="bookmark" size={size} fill="currentColor" />
      </span>
    </span>
  );
}

/**
 * Hold to confirm, for actions that reach other people (sending emails). Press and hold, with a
 * pointer or Space/Enter; the fill shows how long is left and letting go early cancels.
 */
export function HoldButton({
  onConfirm,
  label,
  holdingLabel,
  icon,
  disabled,
  loading,
  className,
}: {
  onConfirm: () => void;
  label: string;
  holdingLabel: string;
  icon?: IconName;
  disabled?: boolean;
  loading?: boolean;
  className?: string;
}) {
  const hold = useHoldToConfirm(onConfirm);
  const holding = hold.progress > 0 && hold.progress < 1;
  useEffect(() => {
    if (!loading) hold.reset();
    // Only the end of loading resets the fill.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [loading]);
  return (
    <button
      type="button"
      disabled={disabled ?? loading}
      aria-busy={loading ? true : undefined}
      aria-label={label}
      onPointerDown={(e) => {
        if (e.button === 0) hold.begin();
      }}
      onPointerUp={hold.cancel}
      onPointerLeave={hold.cancel}
      onPointerCancel={hold.cancel}
      onKeyDown={(e) => {
        if ((e.key === ' ' || e.key === 'Enter') && !e.repeat) {
          e.preventDefault();
          hold.begin();
        }
      }}
      onKeyUp={(e) => {
        if (e.key === ' ' || e.key === 'Enter') hold.cancel();
      }}
      onContextMenu={(e) => {
        e.preventDefault();
      }}
      className={cn(
        'relative inline-flex h-10 items-center justify-center gap-2 overflow-hidden rounded-sm bg-accent px-4 font-medium whitespace-nowrap text-accent-ink select-none touch-none disabled:cursor-not-allowed disabled:opacity-50 pointer-coarse:h-11',
        className,
      )}
    >
      <span
        aria-hidden
        className="absolute inset-0 origin-left bg-accent-strong"
        style={{ transform: `scaleX(${hold.progress})` }}
      />
      {icon && <Icon name={icon} size={16} className="relative" />}
      <span className="relative">{holding ? holdingLabel : label}</span>
    </button>
  );
}

/** The menu's w-56, in pixels at the usual text size. */
const MENU_WIDTH = 224;

export interface MenuItem {
  id: string;
  label: string;
  icon: IconName;
  onSelect: () => void;
  tone?: 'danger';
}

/**
 * A small overflow menu. On a computer it grows out of its button; on a phone it is a list in a sheet, where
 * every line is a thumb tall and a long menu cannot run off the top of the screen. A disclosure with buttons,
 * so Tab walks the items; Escape or a click outside closes it and focus returns to the button.
 */
export function OverflowMenu({
  label,
  items,
  align = 'right',
  quiet = false,
  children,
}: {
  label: string;
  items: MenuItem[];
  /** No frame, for a button repeated on every row of a list. */
  quiet?: boolean;
  align?: 'left' | 'right';
  children?: ReactNode;
}) {
  const phone = useMediaQuery('(width < 48rem)');
  const [open, setOpen] = useState(false);
  const [upward, setUpward] = useState(false);
  // Where the menu starts from the button's left edge, so that it stays inside a narrow screen.
  const [left, setLeft] = useState(0);
  const button = useRef<HTMLButtonElement>(null);
  const panel = useRef<HTMLDivElement>(null);
  const id = useId();

  useEffect(() => {
    if (!open || phone) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setOpen(false);
        button.current?.focus();
      }
    };
    const onDown = (e: PointerEvent) => {
      const target = e.target as Node;
      if (!panel.current?.contains(target) && !button.current?.contains(target)) setOpen(false);
    };
    document.addEventListener('keydown', onKey);
    document.addEventListener('pointerdown', onDown);
    return () => {
      document.removeEventListener('keydown', onKey);
      document.removeEventListener('pointerdown', onDown);
    };
  }, [open, phone]);

  return (
    <div className="relative">
      <button
        ref={button}
        type="button"
        aria-label={children ? label : undefined}
        title={children ? label : undefined}
        aria-expanded={open}
        aria-controls={id}
        onClick={() => {
          // Near the bottom of the screen the menu opens upward, and grows from the button's top edge.
          const box = button.current?.getBoundingClientRect();
          setUpward(box ? box.bottom > window.innerHeight - 60 - items.length * 48 : false);
          if (box) {
            const wanted = align === 'right' ? box.right - MENU_WIDTH : box.left;
            const most = document.documentElement.clientWidth - MENU_WIDTH - 8;
            setLeft(Math.max(8, Math.min(wanted, most)) - box.left);
          }
          setOpen((o) => !o);
        }}
        className={cn(
          'inline-flex h-10 items-center justify-center gap-2 rounded-sm text-ink-2 hover:bg-raised hover:text-ink pointer-coarse:h-11',
          quiet ? 'w-10 pointer-coarse:w-11' : 'w-full border border-line-strong bg-surface px-3',
        )}
      >
        {children ?? (
          <>
            <Icon name="menu" size={16} />
            {label}
          </>
        )}
      </button>
      {phone && (
        <Dialog
          open={open}
          onClose={() => {
            setOpen(false);
          }}
          title={label}
        >
          <ul id={id} className="-mx-5 -mt-2">
            {items.map((item) => (
              <li key={item.id}>
                <button
                  type="button"
                  onClick={() => {
                    setOpen(false);
                    item.onSelect();
                  }}
                  className={cn(
                    'flex min-h-13 w-full items-center gap-4 px-5 py-2.5 text-left active:bg-raised',
                    item.tone === 'danger' ? 'text-danger' : 'text-ink',
                  )}
                >
                  <Icon name={item.icon} size={20} className="shrink-0" />
                  {item.label}
                </button>
              </li>
            ))}
          </ul>
        </Dialog>
      )}
      {open && !phone && (
        <div
          ref={panel}
          id={id}
          className={cn(
            'pop-origin absolute z-40 w-56 rounded-md border border-line-strong bg-surface p-1.5 shadow-[var(--shadow-overlay)]',
            upward ? 'bottom-12' : 'top-12',
          )}
          style={{ left, ['--origin' as string]: `${upward ? 'bottom' : 'top'} ${align}` }}
        >
          {items.map((item) => (
            <button
              key={item.id}
              type="button"
              onClick={() => {
                setOpen(false);
                item.onSelect();
              }}
              className={cn(
                'flex min-h-10 w-full items-center gap-3 rounded-sm px-3 py-2 text-left hover:bg-raised pointer-coarse:min-h-11',
                item.tone === 'danger' ? 'text-danger' : 'text-ink-2 hover:text-ink',
              )}
            >
              <Icon name={item.icon} size={16} className="shrink-0" />
              {item.label}
            </button>
          ))}
        </div>
      )}
    </div>
  );
}

/**
 * Search expand: a search button that opens into a field in place. Typing commits after a short
 * pause, and Escape on an empty field folds it back.
 */
export function ExpandingSearch({
  value,
  onCommit,
  label,
  className,
  placeholder = en.matches.searchShort,
  alwaysOpen = false,
}: {
  value: string;
  onCommit: (value: string) => void;
  label: string;
  className?: string;
  placeholder?: string;
  /** Stay a full search bar, as at the top of a phone app, instead of folding to an icon. */
  alwaysOpen?: boolean;
}) {
  const [opened, setOpen] = useState(value !== '');
  const open = alwaysOpen || opened;
  const [draft, setDraft] = useState(value);
  const input = useRef<HTMLInputElement>(null);
  const commit = useRef(onCommit);
  useEffect(() => {
    commit.current = onCommit;
  }, [onCommit]);
  useEffect(() => {
    setDraft(value);
    if (value) setOpen(true);
  }, [value]);
  useEffect(() => {
    if (draft === value) return;
    const timer = setTimeout(() => {
      commit.current(draft);
    }, 350);
    return () => {
      clearTimeout(timer);
    };
    // The draft is what changes; value only follows the URL.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [draft]);
  return (
    <div
      className={cn(
        'search-expand flex h-11 items-center overflow-hidden border border-line-strong bg-surface',
        alwaysOpen ? 'rounded-full pl-1' : 'rounded-sm',
        open ? 'w-full' : 'w-11',
        className,
      )}
    >
      <button
        type="button"
        aria-label={label}
        aria-expanded={open}
        onClick={() => {
          setOpen(true);
          requestAnimationFrame(() => input.current?.focus());
        }}
        className="inline-flex size-11 shrink-0 items-center justify-center text-ink-2 hover:text-ink"
      >
        <Icon name="search" />
      </button>
      <input
        ref={input}
        type="search"
        aria-label={label}
        tabIndex={open ? 0 : -1}
        value={draft}
        placeholder={placeholder}
        onChange={(e) => {
          setDraft(e.target.value);
        }}
        onKeyDown={(e) => {
          if (e.key === 'Escape' && draft === '') setOpen(false);
        }}
        className="h-full min-w-0 flex-1 bg-transparent pr-3 text-ink outline-none placeholder:text-ink-3"
      />
    </div>
  );
}

/**
 * Tap pill glide for a small single-choice group (aria-pressed buttons): one filled pill slides to
 * the chosen option instead of each option repainting.
 */
export function GlidePills<T extends string>({
  label,
  options,
  value,
  onChange,
}: {
  label: string;
  options: { id: T; name: string }[];
  value: T;
  onChange: (id: T) => void;
}) {
  const refs = useRef<(HTMLButtonElement | null)[]>([]);
  const [pill, setPill] = useState<{ x: number; w: number } | null>(null);
  const index = options.findIndex((o) => o.id === value);
  const names = options.map((o) => o.name).join('|');
  useLayoutEffect(() => {
    const el = refs.current[index];
    if (el) setPill({ x: el.offsetLeft, w: el.offsetWidth });
  }, [index, names]);
  return (
    <div
      role="group"
      aria-label={label}
      // One row that scrolls sideways when it runs out of room: the glide pill only moves along x.
      className="relative flex w-fit max-w-full flex-nowrap gap-1 overflow-x-auto rounded-full border border-line p-1 scrollbar-none"
    >
      {pill && (
        <span
          aria-hidden
          className="pill-glide my-1"
          style={{ width: pill.w, transform: `translateX(${pill.x}px)` }}
        />
      )}
      {options.map((o, i) => {
        const on = o.id === value;
        return (
          <button
            key={o.id || 'all'}
            ref={(el) => {
              refs.current[i] = el;
            }}
            type="button"
            aria-pressed={on}
            onClick={() => {
              onChange(o.id);
            }}
            className={cn(
              'relative h-8 shrink-0 rounded-full px-3 text-sm whitespace-nowrap transition-colors duration-[var(--duration-base)] pointer-coarse:h-11',
              on ? 'text-canvas' : 'text-ink-2 hover:text-ink',
              on && !pill && 'bg-ink',
            )}
          >
            {o.name}
          </button>
        );
      })}
    </div>
  );
}
