import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router';
import { qk } from '@/api/queryKeys';
import { tailoringApi, type CvVersion } from '@/api/tailoring';
import { AtsComparison } from '@/components/domain/AtsComparison';
import { Button } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { SkeletonList } from '@/components/ui/Skeleton';
import { en } from '@/i18n/en';
import { cv as cvText } from '@/i18n/cv';
import { fmt } from '@/i18n/fmt';
import { formatAgeSince } from '@/lib/time';

const t = cvText;

/** The tailored CVs already made, newest first. Phone first: the job's title gets the full width. */
export function VersionsTab({ onView }: { onView: (cv: CvVersion) => void }) {
  const versions = useQuery({
    queryKey: qk.cv.list(),
    queryFn: ({ signal }) => tailoringApi.list({}, signal),
    // A version still being tailored finishes in the background; keep its row current.
    refetchInterval: (q) => (q.state.data?.items.some((v) => v.status === 'PENDING') ? 3000 : false),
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
              <div className="min-w-0">
                <Link
                  to={`/postings/${v.postingId}`}
                  className="font-medium break-words text-ink hover:underline"
                >
                  {v.postingTitle ?? t.openPosting}
                </Link>
                <p className="text-sm text-ink-3">
                  {[v.companyName, v.createdAt ? formatAgeSince(v.createdAt) : null]
                    .filter(Boolean)
                    .join(' · ')}
                </p>
                {v.headline && <p className="mt-1 text-sm text-ink-2">{v.headline}</p>}
              </div>
              <div className="flex flex-wrap items-center gap-2">
                {v.status === 'PENDING' ? (
                  <span className="text-sm text-ink-3" role="status">
                    {en.posting.tailoring}
                  </span>
                ) : v.status === 'FAILED' ? (
                  <span className="text-sm text-danger">{t.failed}</span>
                ) : (
                  <>
                    {v.atsScore != null && (
                      <span className="mr-2 font-display text-lg font-semibold figure">
                        {fmt(t.ats, { n: Math.round(v.atsScore) })}
                      </span>
                    )}
                    <Button
                      size="sm"
                      variant="primary"
                      icon="file"
                      onClick={() => {
                        onView(v);
                      }}
                    >
                      {t.view.action}
                    </Button>
                  </>
                )}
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
              {v.status === 'FAILED' && v.error && <p className="text-sm text-ink-2">{v.error}</p>}
              {v.status === 'READY' && v.missingKeywords.length > 0 && (
                <p className="text-sm text-ink-3">
                  {t.view.notYet}: {v.missingKeywords.slice(0, 8).join(', ')}
                </p>
              )}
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
