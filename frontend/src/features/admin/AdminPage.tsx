import { useQuery } from '@tanstack/react-query';
import { useNavigate, useParams } from 'react-router';
import { identityApi } from '@/api/identity';
import { qk } from '@/api/queryKeys';
import { EmptyState } from '@/components/ui/EmptyState';
import { Page } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { Tabs } from '@/components/ui/Tabs';
import { admin as t } from '@/i18n/admin';
import { Invites } from './Invites';
import { Overview } from './Overview';
import { People } from './People';
import { Sources } from './Sources';

const TABS = ['overview', 'people', 'invites', 'sources'] as const;
type AdminTab = (typeof TABS)[number];

/** Everything an admin does, on one page. The server checks the role again on every request. */
export function AdminPage() {
  const me = useQuery({ queryKey: qk.me, queryFn: ({ signal }) => identityApi.me(signal) });
  const navigate = useNavigate();
  const { section } = useParams();
  const tab: AdminTab = TABS.find((id) => id === section) ?? 'overview';
  const allowed = me.data?.roles.includes('ADMIN');
  return (
    <Page title={t.title} lede={t.lede}>
      {me.isPending ? (
        <Skeleton className="h-40" />
      ) : !allowed ? (
        <EmptyState body={t.only} />
      ) : (
        <>
          <Tabs
            tabs={TABS.map((id) => ({ id, label: t.tabs[id] }))}
            value={tab}
            onChange={(id) =>
              void navigate(id === 'overview' ? '/admin' : `/admin/${id}`, {
                replace: true,
                preventScrollReset: true,
              })
            }
            label={t.title}
            idPrefix="admin"
          />
          <div
            id="admin-panel"
            role="tabpanel"
            aria-labelledby={`admin-tab-${tab}`}
            className="flex flex-col gap-6"
          >
            {tab === 'overview' && <Overview />}
            {tab === 'people' && <People />}
            {tab === 'invites' && <Invites />}
            {tab === 'sources' && <Sources />}
          </div>
        </>
      )}
    </Page>
  );
}
