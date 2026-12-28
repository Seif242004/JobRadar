import { useQuery } from '@tanstack/react-query';
import { qk } from '@/api/queryKeys';
import { tailoringApi } from '@/api/tailoring';
import { Panel } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { ErrorState } from '@/components/ui/ErrorState';
import { en } from '@/i18n/en';

/** The job page's card for it, there once there is a base CV to compare: most people never make one. */
export function AtsPanel({ postingId }: { postingId: string }) {
  const ats = useQuery({
    queryKey: qk.ats(postingId),
    queryFn: ({ signal }) => tailoringApi.ats(postingId, signal),
  });
  if (!ats.data?.results.length) return null;
  return (
    <Panel className="flex flex-col gap-3 p-5" id="ats">
      <h2 className="font-sans text-base font-semibold tracking-normal">{en.posting.atsTitle}</h2>
      <AtsComparison postingId={postingId} />
    </Panel>
  );
}

/** Every base CV scored against one posting by the ATS keyword report, best first. */
export function AtsComparison({ postingId }: { postingId: string }) {
  const ats = useQuery({
    queryKey: qk.ats(postingId),
    queryFn: ({ signal }) => tailoringApi.ats(postingId, signal),
  });
  if (ats.isPending) return <Skeleton className="h-16" />;
  if (ats.isError) return <ErrorState error={ats.error} onRetry={() => void ats.refetch()} />;
  if (ats.data.results.length === 0) return <p className="text-sm text-ink-2">{en.posting.atsEmpty}</p>;
  return (
    <ul className="flex flex-col gap-3">
      {[...ats.data.results]
        .sort((a, b) => b.score - a.score)
        .map((r) => (
          <li key={r.baseCvId} className="text-sm">
            <div className="flex justify-between gap-2">
              <span className="text-ink">{r.name}</span>
              <span className="font-semibold figure">{Math.round(r.score)}</span>
            </div>
            <div
              className="mt-1 h-1.5 rounded-full bg-raised"
              role="meter"
              aria-label={r.name}
              aria-valuemin={0}
              aria-valuemax={100}
              aria-valuenow={Math.round(r.score)}
            >
              <div
                className="h-full rounded-full bg-accent"
                style={{ width: `${Math.min(100, r.score)}%` }}
              />
            </div>
            {r.missingKeywords.length > 0 && (
              <p className="mt-1 text-ink-3">
                {en.posting.missing}: {r.missingKeywords.slice(0, 6).join(', ')}
              </p>
            )}
          </li>
        ))}
    </ul>
  );
}
