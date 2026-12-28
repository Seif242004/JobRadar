import type { ReactNode } from 'react';
import { cn } from '@/lib/cn';
import { Icon } from './Icon';

/**
 * Something to open when wanted: a full-width row with its arrow at the end, the same everywhere. The browser's
 * own black triangle sat in front of the words and pushed a second line out of line.
 */
export function Disclosure({
  summary,
  children,
  className,
  summaryClass,
  open,
}: {
  summary: ReactNode;
  children: ReactNode;
  className?: string;
  summaryClass?: string;
  open?: boolean;
}) {
  return (
    <details className={cn('group', className)} open={open}>
      <summary
        className={cn(
          'flex min-h-11 cursor-pointer list-none items-center gap-3 [&::-webkit-details-marker]:hidden',
          summaryClass,
        )}
      >
        <span className="min-w-0 flex-1">{summary}</span>
        <Icon
          name="chevronDown"
          size={16}
          className="shrink-0 text-ink-3 transition-transform group-open:rotate-180"
        />
      </summary>
      {children}
    </details>
  );
}
