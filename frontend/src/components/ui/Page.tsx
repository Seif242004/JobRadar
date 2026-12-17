import { useEffect, type ReactNode } from 'react';
import { en } from '@/i18n/en';
import { cn } from '@/lib/cn';

/** Page frame: a heading row (title, optional lede and actions) and the body. */
export function Page({
  title,
  kicker,
  lede,
  actions,
  children,
  className,
  wide = false,
}: {
  title: string;
  /** A short mono line above the title, after today's date, like a newspaper dateline. */
  kicker?: string | undefined;
  lede?: ReactNode;
  actions?: ReactNode;
  children: ReactNode;
  className?: string;
  wide?: boolean;
}) {
  // The tab, history and app switcher name the page too (Nielsen #1, visibility of system status).
  useEffect(() => {
    document.title = `${title} · ${en.app.titleSuffix}`;
  }, [title]);
  return (
    <div
      className={cn(
        'mx-auto flex w-full flex-col gap-6 px-4 py-6 md:px-8 md:py-8',
        wide ? 'max-w-7xl' : 'max-w-5xl',
        className,
      )}
    >
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div className="flex flex-col gap-1">
          <p className="figure text-xs tracking-wide text-ink-3 uppercase">
            {dateline()}
            {kicker && <span className="text-accent-strong"> · {kicker}</span>}
          </p>
          <h1 className="text-2xl font-semibold md:text-3xl">{title}</h1>
          {lede && <p className="max-w-prose text-ink-2">{lede}</p>}
        </div>
        {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
      </div>
      {children}
    </div>
  );
}

const DATELINE = new Intl.DateTimeFormat('en-GB', { weekday: 'short', day: 'numeric', month: 'short' });

/** "Wed 17 Dec": the day the user is reading, so the page feels like today's edition. */
function dateline(): string {
  return DATELINE.format(new Date());
}

/** A bordered panel. Panels are the only "card" surface; lists inside use row dividers. */
export function Panel({
  children,
  className,
  as: As = 'section',
  ...rest
}: { children: ReactNode; className?: string; as?: 'section' | 'div' | 'article' } & Record<
  string,
  unknown
>) {
  return (
    <As className={cn('rounded-lg border border-line bg-surface shadow-[var(--edge)]', className)} {...rest}>
      {children}
    </As>
  );
}
