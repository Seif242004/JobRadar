import { useQuery } from '@tanstack/react-query';
import { identityApi } from '@/api/identity';
import { qk } from '@/api/queryKeys';
import { EmptyState } from '@/components/ui/EmptyState';
import { Page } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { settings as settingsText } from '@/i18n/settings';
import { SourceStatusSection } from './SettingsPage';

const t = settingsText;

/** Operator view: every source's health and pause switch. Hidden from people who are not admins. */
export function AdminSourcesPage() {
  const me = useQuery({ queryKey: qk.me, queryFn: ({ signal }) => identityApi.me(signal) });
  return (
    <Page title={t.adminTitle} lede={t.adminLede}>
      {me.isPending ? (
        <Skeleton className="h-40" />
      ) : me.data?.roles.includes('ADMIN') ? (
        <SourceStatusSection />
      ) : (
        <EmptyState body={t.adminOnly} />
      )}
    </Page>
  );
}
