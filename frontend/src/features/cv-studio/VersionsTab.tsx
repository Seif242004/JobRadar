import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router';
import { qk } from '@/api/queryKeys';
import { tailoringApi } from '@/api/tailoring';
import { AtsComparison } from '@/components/domain/AtsComparison';
import { PdfLink } from '@/components/domain/PdfLink';
import { Button } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { SkeletonList } from '@/components/ui/Skeleton';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { formatAgeSince } from '@/lib/time';

const t = en.cv;

export function VersionsTab() {
  const versions = useQuery({
    queryKey: qk.cv.list(),
    queryFn: ({ signal }) => tailoringApi.list(undefined, signal),
  });
  const [compare, setCompare] = useState<string | null>(null);
  if (versions.isPending) return <SkeletonList rows={3} />;
  if (versions.isError) return <ErrorState error={versions.error} onRetry={() => void versions.refetch()} />;
  const items = versions.data.items;
  return (
    <div className="flex flex-col gap-4">
      <p className="text-ink-2">{t.versionsLede}</p>
      {items.length === 0 ? (
        <EmptyState icon="file" body={t.noVersions} />
      ) : (
        <ul className="flex flex-col divide-y divide-line rounded-lg border border-line bg-surface">
          {items.map((v) => (
            <li key={v.id} className="flex flex-col gap-3 p-4">
              <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
                <div className="min-w-0 flex-1">
                  <Link to={`/postings/${v.postingId}`} className="font-medium text-ink hover:underline">
                    {v.postingTitle ?? t.openPosting}
                  </Link>
                  <p className="text-sm text-ink-3">
                    {v.companyName}
                    {v.createdAt && <span className="ml-3">{formatAgeSince(v.createdAt)}</span>}
                  </p>
                </div>
                <span className="font-display text-lg font-semibold tabular">
                  {fmt(t.ats, { n: Math.round(v.atsScore ?? 0) })}
                </span>
                {v.status === 'READY' && <PdfLink cv={v} label={t.pdf} />}
                <Button
                  size="sm"
                  variant="ghost"
                  aria-expanded={compare === v.id}
                  onClick={() => {
                    setCompare(compare === v.id ? null : v.id);
                  }}
                >
                  {t.compareAts}
                </Button>
              </div>
              {compare === v.id && (
                <div className="rounded-md border border-line p-4">
                  <AtsComparison postingId={v.postingId} />
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
