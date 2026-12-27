import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { useSearchParams } from 'react-router';
import { applicationsApi } from '@/api/applications';
import { qk } from '@/api/queryKeys';
import { Page } from '@/components/ui/Page';
import { SkeletonList } from '@/components/ui/Skeleton';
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
  const queue = useQuery({
    queryKey: qk.applications.list('PROPOSED'),
    queryFn: ({ signal }) => applicationsApi.list({ status: 'PROPOSED' }, signal),
  });
  // With nothing to review, the page opens on what is under way. Decided once: approving the last one must
  // not move the person off the screen that says how it went.
  const [start, setStart] = useState<Tab | null>(null);
  const settled = queue.data ?? (queue.isError ? null : undefined);
  if (start === null && settled !== undefined) setStart(settled?.items.length === 0 ? 'tracker' : 'queue');
  const asked = (TABS as readonly string[]).includes(raw ?? '') ? (raw as Tab) : null;
  const tab: Tab = asked ?? start ?? 'queue';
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
        {!asked && !start ? (
          <SkeletonList rows={3} />
        ) : tab === 'queue' ? (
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
