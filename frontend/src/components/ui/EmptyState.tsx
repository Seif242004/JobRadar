import type { ReactNode } from 'react';
import { cn } from '@/lib/cn';
import { Icon, type IconName } from './Icon';

interface EmptyStateProps {
  icon?: IconName;
  title?: string;
  body: ReactNode;
  action?: ReactNode;
  className?: string;
}

/** Says what is missing and offers the next step. No illustrations. */
export function EmptyState({ icon, title, body, action, className }: EmptyStateProps) {
  return (
    <div
      className={cn(
        'flex flex-col items-start gap-3 rounded-md border border-dashed border-line-strong p-6',
        className,
      )}
    >
      {icon && <Icon name={icon} size={22} className="text-ink-3" />}
      {title && <h3 className="text-lg font-semibold">{title}</h3>}
      <p className="max-w-prose text-ink-2">{body}</p>
      {action}
    </div>
  );
}
