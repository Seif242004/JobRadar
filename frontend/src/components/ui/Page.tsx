import { useEffect, type ReactNode } from 'react';
import { en } from '@/i18n/en';
import { cn } from '@/lib/cn';

/** Page frame: a heading row (title, optional lede and actions) and the body. */
export function Page({
  title,
  lede,
  actions,
  children,
  className,
  wide = false,
}: {
  title: string;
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
          <h1 className="text-2xl font-semibold md:text-3xl">{title}</h1>
          {lede && <p className="max-w-prose text-ink-2">{lede}</p>}
        </div>
        {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
      </div>
      {children}
    </div>
  );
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
