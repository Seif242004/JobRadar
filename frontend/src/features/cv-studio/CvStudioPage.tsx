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
import { AtsTab } from '@/features/resume/AtsTab';
import { MyCvTab } from '@/features/resume/MyCvTab';
import { BaseCvsTab } from './BaseCvsTab';
import { BulletsTab } from './BulletsTab';
import { SuggestionsTab } from './SuggestionsTab';
import { VersionsTab } from './VersionsTab';

const TABS = ['resume', 'ats', 'bullets', 'suggestions', 'baseCvs', 'versions'] as const;
type Tab = (typeof TABS)[number];

export function CvStudioPage() {
  const [params, setParams] = useSearchParams();
  const raw = params.get('tab');
  const tab: Tab = (TABS as readonly string[]).includes(raw ?? '') ? (raw as Tab) : 'resume';
  const profile = useProfile();
  const suggestions = useQuery({
    queryKey: qk.suggestions,
    queryFn: ({ signal }) => profileApi.suggestions(signal),
  });
  const drafts = useQuery({ queryKey: qk.drafts, queryFn: ({ signal }) => profileApi.drafts(signal) });

  const go = (next: Tab) => {
    setParams({ tab: next }, { replace: true });
  };

  return (
    <Page title={en.cv.title} wide={tab === 'resume' || tab === 'ats'}>
      <Tabs
        idPrefix="cv"
        label={en.cv.title}
        value={tab}
        onChange={go}
        tabs={TABS.map((id) => ({
          id,
          label: en.cv.tabs[id],
          count:
            id === 'suggestions'
              ? suggestions.data?.length
              : id === 'bullets' && drafts.data?.length
                ? drafts.data.length
                : undefined,
        }))}
      />
      <div id="cv-panel" role="tabpanel" aria-labelledby={`cv-tab-${tab}`}>
        {tab === 'resume' ? (
          <MyCvTab profile={profile.data} onCheck={() => go('ats')} />
        ) : tab === 'ats' ? (
          <AtsTab postingId={params.get('posting')} onOpenEditor={() => go('resume')} />
        ) : tab === 'suggestions' ? (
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
