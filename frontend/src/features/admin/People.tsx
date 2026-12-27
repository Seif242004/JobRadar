import { useQuery } from '@tanstack/react-query';
import { useDeferredValue, useState } from 'react';
import { Link } from 'react-router';
import { adminApi, type Person } from '@/api/admin';
import { qk } from '@/api/queryKeys';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Field, Input } from '@/components/ui/Field';
import { Panel } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { admin as t } from '@/i18n/admin';
import { fmt } from '@/i18n/fmt';
import { ApiError } from '@/lib/http/errors';
import { formatAgeSince, formatDate } from '@/lib/time';

/** Who has an account and when they were last here. Read-only: nobody can be changed or removed from here. */
export function People() {
  const [typed, setTyped] = useState('');
  const everyone = useQuery({
    queryKey: qk.admin.people(''),
    queryFn: ({ signal }) => adminApi.people('', signal),
    retry: (n, e) => !(e instanceof ApiError && e.status === 404) && n < 2,
  });
  // The first answer holds everyone on a server this size, so typing filters it without a request.
  const partial = everyone.data !== undefined && everyone.data.items.length < everyone.data.total;
  const q = useDeferredValue(typed.trim().toLowerCase());
  const found = useQuery({
    queryKey: qk.admin.people(q),
    queryFn: ({ signal }) => adminApi.people(q, signal),
    enabled: partial && q.length > 1,
  });
  const here = (everyone.data?.items ?? []).filter(
    (p) => !q || p.displayName.toLowerCase().includes(q) || p.email.includes(q),
  );
  const list = partial && q.length > 1 ? (found.data?.items ?? here) : here;

  if (everyone.isPending) return <Skeleton className="h-64" />;
  if (everyone.isError) {
    return everyone.error instanceof ApiError && everyone.error.status === 404 ? (
      <EmptyState body={t.needsNewServer} />
    ) : (
      <ErrorState error={everyone.error} onRetry={() => void everyone.refetch()} />
    );
  }
  const total = everyone.data.total;
  return (
    <Panel aria-labelledby="people-title" className="p-5 md:p-6">
      <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
        <h2 id="people-title" className="text-xl font-semibold">
          {t.peopleTitle}
        </h2>
        <p className="text-sm text-ink-3">{total === 1 ? t.peopleOne : fmt(t.peopleTotal, { n: total })}</p>
      </div>
      <div className="mt-4 flex flex-wrap items-end justify-between gap-3">
        <Field label={t.peopleSearch} hint={t.peopleSearchHint} className="w-full sm:max-w-xs">
          <Input type="search" value={typed} onChange={(e) => setTyped(e.target.value)} />
        </Field>
        <Link
          to="/admin/invites"
          className="min-h-11 content-center font-medium text-accent-strong hover:underline"
        >
          {t.peopleInvite}
        </Link>
      </div>
      {list.length === 0 ? (
        <p className="mt-5 text-ink-2">{t.peopleNone}</p>
      ) : (
        <ul className="mt-5 divide-y divide-line">
          {list.map((p) => (
            <PersonRow key={p.id} person={p} />
          ))}
        </ul>
      )}
      {partial && !q && (
        <p className="mt-4 text-sm text-ink-3">
          {fmt(t.peopleShown, { shown: everyone.data.items.length, n: total })}
        </p>
      )}
    </Panel>
  );
}

function PersonRow({ person }: { person: Person }) {
  return (
    <li className="flex flex-col gap-1 py-3 sm:flex-row sm:items-center sm:justify-between sm:gap-4">
      <div className="min-w-0">
        <p className="flex items-center gap-2 font-medium">
          <span className="truncate">{person.displayName}</span>
          {person.admin && (
            <span className="rounded-full border border-line-strong px-2 py-0.5 text-xs text-ink-2">
              {t.personAdmin}
            </span>
          )}
        </p>
        <p className="truncate text-sm text-ink-3">{person.email}</p>
      </div>
      <p className="shrink-0 text-sm text-ink-3">
        {fmt(t.personJoined, { date: formatDate(person.createdAt) })} ·{' '}
        {person.lastSeenAt ? fmt(t.personSeen, { age: formatAgeSince(person.lastSeenAt) }) : t.personNever}
      </p>
    </li>
  );
}
