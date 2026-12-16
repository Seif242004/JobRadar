import { useQuery } from '@tanstack/react-query';
import { useSearchParams } from 'react-router';
import { profileApi } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { ErrorState } from '@/components/ui/ErrorState';
import { Page } from '@/components/ui/Page';
import { SkeletonList } from '@/components/ui/Skeleton';
import { Tabs } from '@/components/ui/Tabs';
import { useProfile } from '@/features/matches/useProfile';
import { en } from '@/i18n/en';
import { BaseCvsTab } from './BaseCvsTab';
import { BulletsTab } from './BulletsTab';
import { SuggestionsTab } from './SuggestionsTab';
import { VersionsTab } from './VersionsTab';

const TABS = ['bullets', 'suggestions', 'baseCvs', 'versions'] as const;
type Tab = (typeof TABS)[number];

export function CvStudioPage() {
  const [params, setParams] = useSearchParams();
  const raw = params.get('tab');
  const tab: Tab = (TABS as readonly string[]).includes(raw ?? '') ? (raw as Tab) : 'bullets';
  const profile = useProfile();
  const suggestions = useQuery({
    queryKey: qk.suggestions,
    queryFn: ({ signal }) => profileApi.suggestions(signal),
  });
  const drafts = useQuery({ queryKey: qk.drafts, queryFn: ({ signal }) => profileApi.drafts(signal) });

  return (
    <Page title={en.cv.title}>
      <Tabs
        idPrefix="cv"
        label={en.cv.title}
        value={tab}
        onChange={(next) => {
          setParams({ tab: next }, { replace: true });
        }}
        tabs={TABS.map((id) => ({
          id,
          label: en.cv.tabs[id],
          count:
            id === 'suggestions'
              ? suggestions.data?.items.length
              : id === 'bullets' && drafts.data?.items.length
                ? drafts.data.items.length
                : undefined,
        }))}
      />
      <div id="cv-panel" role="tabpanel" aria-labelledby={`cv-tab-${tab}`}>
        {tab === 'suggestions' ? (
          <SuggestionsTab />
        ) : tab === 'versions' ? (
          <VersionsTab />
        ) : profile.isPending ? (
          <SkeletonList />
        ) : profile.isError ? (
          <ErrorState error={profile.error} onRetry={() => void profile.refetch()} />
        ) : tab === 'baseCvs' ? (
          <BaseCvsTab profile={profile.data} />
        ) : (
          <BulletsTab profile={profile.data} />
        )}
      </div>
    </Page>
  );
}
