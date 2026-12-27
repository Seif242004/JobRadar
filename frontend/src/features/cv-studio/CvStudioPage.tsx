import { useQuery } from '@tanstack/react-query';
import { useSearchParams } from 'react-router';
import { profileApi } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { ErrorState } from '@/components/ui/ErrorState';
import { Page } from '@/components/ui/Page';
import { SkeletonList } from '@/components/ui/Skeleton';
import { Tabs } from '@/components/ui/Tabs';
import { useProfile } from '@/features/matches/useProfile';
import { cv as cvText } from '@/i18n/cv';
import { MyCvTab } from '@/features/resume/MyCvTab';
import { BankTab } from './BankTab';
import { TailorTab } from './TailorTab';

/** Three steps: the CV itself, fitting it to a job, and the bullets behind it. */
const TABS = ['cv', 'tailor', 'bullets'] as const;
type Tab = (typeof TABS)[number];

/** Links from before the three steps (copilot cards, onboarding, bookmarks) still land in the right place. */
const OLD_TABS: Record<string, Tab> = {
  resume: 'cv',
  ats: 'tailor',
  versions: 'tailor',
  suggestions: 'bullets',
  baseCvs: 'bullets',
};

function tabFrom(raw: string | null): Tab {
  if ((TABS as readonly string[]).includes(raw ?? '')) return raw as Tab;
  return OLD_TABS[raw ?? ''] ?? 'cv';
}

export function CvStudioPage() {
  const [params, setParams] = useSearchParams();
  const tab = tabFrom(params.get('tab'));
  const postingId = params.get('posting');
  const profile = useProfile();
  const suggestions = useQuery({
    queryKey: qk.suggestions,
    queryFn: ({ signal }) => profileApi.suggestions(signal),
  });
  const drafts = useQuery({ queryKey: qk.drafts, queryFn: ({ signal }) => profileApi.drafts(signal) });
  const waiting = (suggestions.data?.length ?? 0) + (drafts.data?.length ?? 0);

  const go = (next: Tab) => {
    setParams({ tab: next }, { replace: true, preventScrollReset: true });
  };
  const pick = (id: string) => {
    setParams(id ? { tab: 'tailor', posting: id } : { tab: 'tailor' }, {
      replace: true,
      preventScrollReset: true,
    });
  };

  return (
    <Page title={cvText.title} wide={tab !== 'bullets'}>
      <Tabs
        idPrefix="cv"
        label={cvText.title}
        value={tab}
        onChange={go}
        tabs={TABS.map((id) => ({
          id,
          label: cvText.steps[id],
          count: id === 'bullets' && waiting > 0 ? waiting : undefined,
        }))}
      />
      <div id="cv-panel" role="tabpanel" aria-labelledby={`cv-tab-${tab}`}>
        {tab === 'cv' ? (
          <MyCvTab profile={profile.data} onCheck={() => go('tailor')} />
        ) : tab === 'tailor' ? (
          <TailorTab postingId={postingId} onPick={pick} onOpenEditor={() => go('cv')} />
        ) : profile.isPending ? (
          <SkeletonList />
        ) : profile.isError ? (
          <ErrorState error={profile.error} onRetry={() => void profile.refetch()} />
        ) : (
          <BankTab profile={profile.data} />
        )}
      </div>
    </Page>
  );
}
