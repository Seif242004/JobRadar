import { useSyncExternalStore } from 'react';
import { Spinner } from '@/components/ui/Spinner';
import { en } from '@/i18n/en';
import { wakeState } from '@/lib/http/wake';

function subscribe(listener: () => void) {
  return wakeState.subscribe(listener);
}

function snapshot() {
  return wakeState.wakingSince;
}

/**
 * One calm line while the free server starts after sleeping. Requests wait behind it (wake.ts), so
 * screens show their usual loading state rather than errors.
 */
export function WakeBanner() {
  const wakingSince = useSyncExternalStore(subscribe, snapshot, () => null);
  if (wakingSince === null) return null;
  return (
    <div className="pointer-events-none fixed inset-x-0 top-3 z-50 flex justify-center px-4">
      <div
        role="status"
        aria-live="polite"
        className="pointer-events-auto flex max-w-md items-start gap-3 rounded-md border border-line-strong bg-surface px-4 py-2 text-sm text-ink shadow-[var(--shadow-overlay)]"
      >
        <span className="mt-0.5 text-ink-3">
          <Spinner size={16} />
        </span>
        <span>
          <span className="font-semibold">{en.app.waking.title}</span> {en.app.waking.body}
        </span>
      </div>
    </div>
  );
}
