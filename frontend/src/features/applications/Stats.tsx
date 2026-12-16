import { useQuery } from '@tanstack/react-query';
import { applicationsApi } from '@/api/applications';
import { qk } from '@/api/queryKeys';
import { BarChart } from '@/components/ui/BarChart';
import { ErrorState } from '@/components/ui/ErrorState';
import { Panel } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { en } from '@/i18n/en';
import { formatDate } from '@/lib/time';

const t = en.applications;

export function Stats() {
  const stats = useQuery({
    queryKey: qk.applications.stats,
    queryFn: ({ signal }) => applicationsApi.stats(signal),
  });
  if (stats.isPending) return <Skeleton className="h-72" />;
  if (stats.isError) return <ErrorState error={stats.error} onRetry={() => void stats.refetch()} />;
  const s = stats.data;
  return (
    <div className="flex flex-col gap-6">
      <dl className="grid gap-4 sm:grid-cols-3">
        {[
          { label: t.responseRate, value: `${Math.round(s.responseRate * 100)}%` },
          { label: t.interviews, value: String(s.interviewsWithin21Days) },
          { label: t.approvalsToday, value: `${s.approvedToday} / ${s.dailyCap}` },
        ].map((item) => (
          <Panel as="div" key={item.label} className="flex flex-col gap-1 p-5">
            <dt className="text-sm text-ink-2">{item.label}</dt>
            <dd className="font-display text-3xl font-semibold tabular">{item.value}</dd>
          </Panel>
        ))}
      </dl>

      <Panel className="p-5">
        <h2 className="mb-4 text-lg font-semibold">{t.perWeek}</h2>
        {s.weekly.length === 0 ? (
          <p className="text-ink-2">{t.trackerEmpty}</p>
        ) : (
          <BarChart
            valueLabel={t.applicationsLabel}
            partLabel={t.responses}
            data={s.weekly.map((w) => ({
              key: w.weekStart,
              label: formatDate(w.weekStart),
              value: w.applications,
              part: w.responses,
            }))}
          />
        )}
      </Panel>
    </div>
  );
}
