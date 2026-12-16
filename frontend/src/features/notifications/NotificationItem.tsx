import { Link } from 'react-router';
import type { Notification } from '@/api/notifications';
import { hrefOf } from './useNotifications';
import { cn } from '@/lib/cn';
import { formatAgeSince } from '@/lib/time';

export function NotificationItem({
  n,
  onOpen,
  compact = false,
}: {
  n: Notification;
  onOpen?: () => void;
  /** Two lines of body at most, for the bell's short list. */
  compact?: boolean;
}) {
  const href = hrefOf(n);
  const content = (
    <>
      <span
        aria-hidden
        className={cn('mt-1.5 size-2 shrink-0 rounded-full', n.readAt ? 'bg-transparent' : 'bg-accent')}
      />
      <span className="min-w-0 flex-1">
        <span
          className={cn('block', compact && 'line-clamp-2', n.readAt ? 'text-ink-2' : 'font-medium text-ink')}
        >
          {n.title}
        </span>
        {n.body && (
          <span className={cn('block text-sm text-ink-3', compact && 'line-clamp-2')}>{n.body}</span>
        )}
        <span className="block text-xs text-ink-3">{formatAgeSince(n.sentAt)}</span>
      </span>
    </>
  );
  const classes = 'flex items-start gap-3 px-4 py-3 text-left';
  return href ? (
    <Link to={href} onClick={onOpen} className={cn(classes, 'hover:bg-raised')}>
      {content}
    </Link>
  ) : (
    <div className={classes}>{content}</div>
  );
}
