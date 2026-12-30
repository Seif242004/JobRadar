import { Button } from '@/components/ui/Button';
import { Spinner } from '@/components/ui/Spinner';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { keptState, type KeptQuery } from '@/lib/kept';
import { formatAgeSince } from '@/lib/time';

/** Says that the list below is from an earlier visit, and lets the person ask again when nobody answered. */
export function KeptNote({ query }: { query: KeptQuery }) {
  const state = keptState(query);
  if (state === 'current' || query.dataUpdatedAt === 0) return null;
  const ago = formatAgeSince(new Date(query.dataUpdatedAt).toISOString());
  return (
    <div
      role="status"
      className="flex items-center gap-3 rounded-md border border-line bg-raised px-4 py-2 text-sm text-ink-2"
    >
      {state === 'asking' && (
        <span className="shrink-0 text-ink-3">
          <Spinner size={16} />
        </span>
      )}
      <span className="min-w-0 flex-1">
        {fmt(state === 'asking' ? en.app.kept.asking : en.app.kept.failed, { ago })}
      </span>
      {state === 'failed' && (
        <Button size="sm" onClick={() => void query.refetch()}>
          {en.app.retry}
        </Button>
      )}
    </div>
  );
}
