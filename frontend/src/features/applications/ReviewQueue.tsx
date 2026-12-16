import { useQuery } from '@tanstack/react-query';
import { useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router';
import { applicationsApi } from '@/api/applications';
import { qk } from '@/api/queryKeys';
import { FitScore } from '@/components/domain/FitScore';
import { Button, ButtonLink } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { SkeletonList } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { formatAgeSince } from '@/lib/time';
import { useBulkApprove } from './useBulkApprove';

const t = en.applications;

export function ReviewQueue() {
  const toast = useToast();
  const queue = useQuery({
    queryKey: qk.applications.list('PROPOSED'),
    queryFn: ({ signal }) => applicationsApi.list({ status: 'PROPOSED' }, signal),
  });
  const stats = useQuery({
    queryKey: qk.applications.stats,
    queryFn: ({ signal }) => applicationsApi.stats(signal),
  });
  const { run, progress } = useBulkApprove();
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [lastResult, setLastResult] = useState<string | null>(null);
  const selectAllRef = useRef<HTMLInputElement>(null);

  const items = useMemo(() => queue.data?.items ?? [], [queue.data]);
  // Drop selections that left the queue (approved elsewhere, or by the bulk run).
  const live = useMemo(
    () => new Set([...selected].filter((id) => items.some((a) => a.id === id))),
    [selected, items],
  );
  const remaining = stats.data ? Math.max(0, stats.data.dailyCap - stats.data.approvedToday) : Infinity;
  const allSelected = items.length > 0 && live.size === items.length;
  const overCap = live.size > remaining;

  useEffect(() => {
    if (selectAllRef.current) selectAllRef.current.indeterminate = live.size > 0 && !allSelected;
  }, [live.size, allSelected]);

  const approve = async () => {
    const ids = items.filter((a) => live.has(a.id)).map((a) => a.id);
    setLastResult(null);
    const result = await run(ids);
    setSelected(new Set(result.failed.map((f) => f.id)));
    const parts = [fmt(t.approvedResult, { n: result.approved.length })];
    if (result.failed[0])
      parts.push(fmt(t.failedResult, { n: result.failed.length, reason: result.failed[0].reason }));
    setLastResult(parts.join(' '));
    toast.show(parts[0] ?? '', result.failed.length ? 'error' : 'success');
  };

  if (queue.isPending) return <SkeletonList rows={3} />;
  if (queue.isError) return <ErrorState error={queue.error} onRetry={() => void queue.refetch()} />;

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="text-ink-2">{t.queueLede}</p>
        {stats.data && (
          <p className={remaining === 0 ? 'text-sm font-medium text-warm' : 'text-sm text-ink-2'}>
            {remaining === 0
              ? t.capReached
              : fmt(t.cap, { used: stats.data.approvedToday, cap: stats.data.dailyCap })}
          </p>
        )}
      </div>

      {items.length === 0 ? (
        <EmptyState
          icon="briefcase"
          body={t.queueEmpty}
          action={
            <ButtonLink to="/matches?band=HOT" size="sm">
              {t.queueEmptyAction}
            </ButtonLink>
          }
        />
      ) : (
        <div className="rounded-lg border border-line bg-surface">
          <div className="flex flex-wrap items-center gap-3 border-b border-line px-4 py-3">
            <label className="flex items-center gap-2.5 text-sm font-medium">
              <input
                ref={selectAllRef}
                type="checkbox"
                className="size-4 accent-[var(--accent)]"
                checked={allSelected}
                onChange={(e) => {
                  setSelected(e.target.checked ? new Set(items.map((a) => a.id)) : new Set());
                }}
              />
              {t.selectAll}
            </label>
            <span className="text-sm text-ink-3" aria-live="polite">
              {progress ? fmt(t.approving, progress) : fmt(t.selectedCount, { n: live.size })}
            </span>
            <Button
              className="ml-auto"
              size="sm"
              variant="primary"
              icon="check"
              disabled={live.size === 0 || overCap || progress !== null}
              loading={progress !== null}
              onClick={() => void approve()}
            >
              {t.approveSelected}
            </Button>
          </div>
          {overCap && (
            <p role="alert" className="border-b border-line px-4 py-2 text-sm text-warm">
              {fmt(t.overCap, { n: remaining })}
            </p>
          )}
          {lastResult && <p className="border-b border-line px-4 py-2 text-sm text-ink-2">{lastResult}</p>}
          <ul className="divide-y divide-line">
            {items.map((a) => (
              <li key={a.id} className="flex items-start gap-3 px-4 py-3">
                <input
                  type="checkbox"
                  className="mt-1 size-4 shrink-0 accent-[var(--accent)]"
                  aria-label={`${a.postingTitle ?? a.postingId}, ${a.companyName ?? ''}`}
                  checked={live.has(a.id)}
                  onChange={(e) => {
                    const next = new Set(live);
                    if (e.target.checked) next.add(a.id);
                    else next.delete(a.id);
                    setSelected(next);
                  }}
                />
                <FitScore fit={a.fitScore} />
                <div className="min-w-0 flex-1">
                  <Link to={`/postings/${a.postingId}`} className="font-medium text-ink hover:underline">
                    {a.postingTitle ?? a.postingId}
                  </Link>
                  <p className="flex flex-wrap gap-x-3 text-sm text-ink-2">
                    {a.companyName && <span>{a.companyName}</span>}
                    {a.channel && <span>{fmt(t.viaChannel, { channel: a.channel.toLowerCase() })}</span>}
                    <span className="text-ink-3">{formatAgeSince(a.createdAt)}</span>
                    {a.proposedBy && <span className="text-ink-3">{t.proposedBy[a.proposedBy]}</span>}
                  </p>
                  {a.coverNote && <p className="mt-1 line-clamp-2 text-sm text-ink-3">{a.coverNote}</p>}
                </div>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
