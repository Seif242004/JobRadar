import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';
import { Button } from './Button';

/** Inline failure for a query: what happened and a retry. */
export function ErrorState({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  return (
    <div
      role="alert"
      className="flex flex-col items-start gap-3 rounded-md border border-danger/40 bg-danger-soft p-4"
    >
      <p className="text-ink">{fmt(en.errors.queryFailed, { detail: messageOf(error) })}</p>
      {onRetry && (
        <Button size="sm" onClick={onRetry}>
          {en.app.retry}
        </Button>
      )}
    </div>
  );
}
