import { useQuery } from '@tanstack/react-query';
import { applicationsApi } from '@/api/applications';
import { qk } from '@/api/queryKeys';
import { BarChart } from '@/components/ui/BarChart';
import { ErrorState } from '@/components/ui/ErrorState';
import { Panel } from '@/components/ui/Page';
import { plainSourceName } from '@/features/settings/sources';
import { Skeleton } from '@/components/ui/Skeleton';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { formatDate } from '@/lib/time';

const t = en.applications;
/** Under this many, a percentage says more than the numbers do: one answer out of one is not "100%". */
const FEW = 5;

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
      {s.sent === 0 && <p className="max-w-prose text-ink-2">{t.statsEmpty}</p>}
      <dl className="grid grid-cols-2 gap-3 sm:gap-4 lg:grid-cols-4">
        {[
          { label: t.sent, value: String(s.sent), note: '' },
          {
            label: t.responseRate,
            value: s.sent === 0 ? t.noRateYet : `${Math.round(s.responseRate * 100)}%`,
            note: s.sent === 0 ? '' : fmt(t.answered, { n: s.responses, of: s.sent }),
          },
          {
            label: fmt(t.interviews, { days: s.interviewWindowDays }),
            value: String(s.interviewsWithin21Days),
            note: '',
          },
          { label: t.approvalsToday, value: `${s.approvedToday} / ${s.dailyCap}`, note: '' },
        ].map((item) => (
          <Panel as="div" key={item.label} className="flex flex-col justify-between gap-1 p-4 sm:p-5">
            <dt className="text-sm text-ink-2">{item.label}</dt>
            <dd className="flex flex-wrap items-baseline gap-x-2 font-display text-2xl font-semibold figure sm:text-3xl">
              {item.value}
              {item.note && <span className="font-sans text-sm font-normal text-ink-3">{item.note}</span>}
            </dd>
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

      {s.bySource.length > 0 && (
        <Panel className="p-5">
          <h2 className="mb-4 text-lg font-semibold">{t.bySource}</h2>
          <table className="w-full text-sm">
            <thead className="text-left text-ink-2">
              <tr>
                <th className="py-1 font-medium">{t.source}</th>
                <th className="py-1 text-right font-medium">{t.sent}</th>
                <th className="py-1 text-right font-medium">{t.responseRate}</th>
              </tr>
            </thead>
            <tbody className="figure">
              {s.bySource.map((row) => (
                <tr key={row.key} className="border-t border-line">
                  <td className="py-1.5 font-sans">{plainSourceName(row.key)}</td>
                  <td className="py-1.5 text-right">{row.sent}</td>
                  <td className="py-1.5 text-right">
                    {row.sent < FEW
                      ? fmt(t.answered, { n: row.responses, of: row.sent })
                      : `${Math.round(row.responseRate * 100)}%`}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Panel>
      )}
    </div>
  );
}
