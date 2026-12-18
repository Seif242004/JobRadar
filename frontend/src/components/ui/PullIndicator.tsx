import { en } from '@/i18n/en';
import { cn } from '@/lib/cn';
import { PULL_TRIGGER, type PullState } from '@/lib/usePullToRefresh';
import { Icon } from './Icon';
import { Spinner } from './Spinner';

/**
 * The round marker that follows a pull-to-refresh down from under the header. The arrow turns as
 * the pull nears the trigger and flips when letting go will refresh; then it becomes a spinner.
 */
export function PullIndicator({ pull }: { pull: PullState }) {
  if (pull.distance <= 0 && !pull.refreshing) return null;
  const turn = Math.min(1, pull.distance / PULL_TRIGGER) * 180;
  return (
    <div
      aria-hidden={!pull.refreshing}
      role={pull.refreshing ? 'status' : undefined}
      className="pointer-events-none fixed inset-x-0 z-20 flex justify-center md:hidden"
      style={{ top: `calc(var(--chrome-h, 3.5rem) + ${pull.distance - 40}px)` }}
    >
      <span
        className={cn(
          'flex size-10 items-center justify-center rounded-full border bg-surface shadow-[var(--shadow-overlay)]',
          pull.armed ? 'border-accent text-accent-strong' : 'border-line-strong text-ink-2',
        )}
      >
        {pull.refreshing ? (
          <Spinner size={18} label={en.app.refreshing} />
        ) : (
          <Icon name="arrowDown" size={18} style={{ transform: `rotate(${turn}deg)` }} />
        )}
      </span>
    </div>
  );
}
