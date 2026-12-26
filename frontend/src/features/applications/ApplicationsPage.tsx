import { useQuery } from '@tanstack/react-query';
import { useSearchParams } from 'react-router';
import { applicationsApi } from '@/api/applications';
import { qk } from '@/api/queryKeys';
import { Page } from '@/components/ui/Page';
import { Tabs } from '@/components/ui/Tabs';
import { en } from '@/i18n/en';
import { FollowUps } from './FollowUps';
import { ReviewQueue } from './ReviewQueue';
import { Stats } from './Stats';
import { Tracker } from './Tracker';

const TABS = ['queue', 'tracker', 'followUps', 'stats'] as const;
type Tab = (typeof TABS)[number];

export function ApplicationsPage() {
  const [params, setParams] = useSearchParams();
  const raw = params.get('tab');
  const tab: Tab = (TABS as readonly string[]).includes(raw ?? '') ? (raw as Tab) : 'queue';
  const queue = useQuery({
    queryKey: qk.applications.list('PROPOSED'),
    queryFn: ({ signal }) => applicationsApi.list({ status: 'PROPOSED' }, signal),
  });
  const followUps = useQuery({
    queryKey: qk.applications.followUps,
    queryFn: ({ signal }) => applicationsApi.followUpsDue(signal),
  });
  const counts: Partial<Record<Tab, number | undefined>> = {
    queue: queue.data?.items.length,
    followUps: followUps.data?.length,
  };
  return (
    <Page title={en.applications.title} wide={tab === 'tracker'}>
      <Tabs
        idPrefix="apps"
        label={en.applications.title}
        value={tab}
        onChange={(next) => {
          setParams({ tab: next }, { replace: true, preventScrollReset: true });
        }}
        tabs={TABS.map((id) => ({
          id,
          label: en.applications.tabs[id],
          count: counts[id],
        }))}
      />
      <div id="apps-panel" role="tabpanel" aria-labelledby={`apps-tab-${tab}`} className="min-w-0">
        {tab === 'queue' ? (
          <ReviewQueue />
        ) : tab === 'tracker' ? (
          <Tracker />
        ) : tab === 'followUps' ? (
          <FollowUps />
        ) : (
          <Stats />
        )}
      </div>
    </Page>
  );
}
