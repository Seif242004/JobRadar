import { useInfiniteQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { identityApi, type Invite } from '@/api/identity';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { Dialog } from '@/components/ui/Dialog';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Field, Input, Select } from '@/components/ui/Field';
import { Icon } from '@/components/ui/Icon';
import { Panel } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { admin as t } from '@/i18n/admin';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { messageOf } from '@/lib/http/errors';
import { formatDate } from '@/lib/time';

const DAY_CHOICES = [1, 7, 14, 30, 90] as const;
/** One request each, so a batch stays small. */
const HOW_MANY = [1, 5, 10, 20] as const;

/** Create one-time invite codes, send them, and revoke the ones nobody used. */
export function Invites() {
  return (
    <>
      <CreateInvite />
      <InviteList />
    </>
  );
}

/** The sign-up page with the code already filled in. */
const inviteLink = (code: string) =>
  new URL(`${import.meta.env.BASE_URL}join?invite=${encodeURIComponent(code)}`, window.location.origin).href;

const canShare = typeof navigator !== 'undefined' && typeof navigator.share === 'function';

/** The phone's own share sheet; closing it is not an error. */
async function share(code: string) {
  try {
    await navigator.share({ text: t.inviteShareText, url: inviteLink(code) });
  } catch {
    // The person closed the sheet.
  }
}

async function copy(text: string, done: string, toast: ReturnType<typeof useToast>) {
  try {
    await navigator.clipboard.writeText(text);
    toast.show(done, 'success');
  } catch {
    toast.show(t.inviteCopyFailed, 'error');
  }
}

function CreateInvite() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [email, setEmail] = useState('');
  const [days, setDays] = useState(7);
  const [many, setMany] = useState(1);
  const [created, setCreated] = useState<string[]>([]);
  const forOne = email.trim() !== '';
  const wanted = forOne ? 1 : many;
  const create = useMutation({
    mutationFn: async () => {
      const codes: string[] = [];
      for (let i = 0; i < wanted; i++) {
        try {
          const invite = await identityApi.createInvite({
            email: email.trim() || undefined,
            expiresInDays: days,
          });
          codes.push(invite.code);
        } catch (e) {
          // Codes already made are real: show them instead of losing them.
          if (codes.length === 0) throw e;
          toast.show(fmt(t.inviteSomeFailed, { n: codes.length, total: wanted }), 'error');
          break;
        }
      }
      return codes;
    },
    onSuccess: (codes) => {
      setCreated(codes);
      setEmail('');
      void queryClient.invalidateQueries({ queryKey: qk.invites });
      void queryClient.invalidateQueries({ queryKey: qk.admin.overview });
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  const first = created[0];
  return (
    <Panel aria-labelledby="invite-new-title" className="p-5 md:p-6">
      <h2 id="invite-new-title" className="text-xl font-semibold">
        {t.inviteNew}
      </h2>
      <p className="mt-1 max-w-prose text-ink-2">{t.invitesLede}</p>
      <form
        className="mt-5 grid grid-cols-2 gap-4 sm:grid-cols-[1fr_9rem_9rem] sm:items-start"
        noValidate
        onSubmit={(e) => {
          e.preventDefault();
          create.mutate();
        }}
      >
        <Field label={t.inviteEmail} hint={t.inviteEmailHint} className="col-span-2 sm:col-span-1">
          <Input type="email" autoComplete="off" value={email} onChange={(e) => setEmail(e.target.value)} />
        </Field>
        <Field label={t.inviteDays}>
          <Select value={String(days)} onChange={(e) => setDays(Number(e.target.value))}>
            {DAY_CHOICES.map((n) => (
              <option key={n} value={n}>
                {n === 1 ? t.inviteOneDay : fmt(t.inviteDayCount, { n })}
              </option>
            ))}
          </Select>
        </Field>
        <Field label={t.inviteHowMany}>
          <Select value={String(wanted)} disabled={forOne} onChange={(e) => setMany(Number(e.target.value))}>
            {HOW_MANY.map((n) => (
              <option key={n} value={n}>
                {n}
              </option>
            ))}
          </Select>
        </Field>
        <div className="col-span-full">
          <Button type="submit" variant="primary" icon="plus" loading={create.isPending}>
            {wanted === 1 ? t.inviteCreate : fmt(t.inviteCreateMany, { n: wanted })}
          </Button>
        </div>
      </form>
      {first !== undefined && (
        <div
          role="status"
          className="mt-5 flex flex-col gap-3 rounded-md border border-line bg-raised p-4 sm:flex-row sm:items-center sm:justify-between"
        >
          <p className="text-ink-2">
            {created.length === 1
              ? fmt(t.inviteCreated, { code: first })
              : fmt(t.invitesCreated, { n: created.length })}
          </p>
          <div className="flex shrink-0 flex-wrap gap-2">
            {created.length === 1 && canShare && (
              <Button size="sm" icon="share" onClick={() => void share(first)}>
                {t.inviteShare}
              </Button>
            )}
            <Button
              size="sm"
              variant="primary"
              onClick={() =>
                void copy(
                  created.map(inviteLink).join('\n'),
                  created.length === 1 ? t.inviteLinkCopied : fmt(t.invitesCopied, { n: created.length }),
                  toast,
                )
              }
            >
              {created.length === 1 ? t.inviteCopyLink : t.inviteCopyAll}
            </Button>
          </div>
        </div>
      )}
    </Panel>
  );
}

function InviteList() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const list = useInfiniteQuery({
    queryKey: qk.invites,
    queryFn: ({ pageParam, signal }) => identityApi.invites(pageParam, signal),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (page) => page.nextCursor ?? undefined,
  });
  const [confirming, setConfirming] = useState<Invite | null>(null);
  const revoke = useMutation({
    mutationFn: (code: string) => identityApi.revokeInvite(code),
    onSuccess: (_, code) => {
      setConfirming(null);
      toast.show(fmt(t.inviteRevoked, { code }), 'success');
      void queryClient.invalidateQueries({ queryKey: qk.invites });
      void queryClient.invalidateQueries({ queryKey: qk.admin.overview });
    },
    onError: (e) => {
      setConfirming(null);
      toast.show(messageOf(e), 'error');
    },
  });
  const all = list.data?.pages.flatMap((p) => p.items) ?? [];
  const waiting = all.filter((i) => i.status === 'PENDING');
  const done = all.filter((i) => i.status !== 'PENDING');
  const row = (invite: Invite) => (
    <InviteRow
      key={invite.code}
      invite={invite}
      onCopy={(what) =>
        void copy(
          what === 'link' ? inviteLink(invite.code) : invite.code,
          what === 'link' ? t.inviteLinkCopied : t.inviteCopied,
          toast,
        )
      }
      onRevoke={() => setConfirming(invite)}
    />
  );
  return (
    <Panel aria-labelledby="invite-list-title" className="p-5 md:p-6">
      <h2 id="invite-list-title" className="text-xl font-semibold">
        {t.invitesListTitle}
      </h2>
      <div className="mt-5">
        {list.isPending ? (
          <Skeleton className="h-32" />
        ) : list.isError ? (
          <ErrorState error={list.error} onRetry={() => void list.refetch()} />
        ) : all.length === 0 ? (
          <EmptyState body={t.invitesEmpty} />
        ) : (
          <>
            <h3 className="font-sans text-base font-semibold tracking-normal">
              {fmt(t.invitesWaiting, { n: waiting.length })}
            </h3>
            {waiting.length > 0 && (
              <ul className="mt-2 divide-y divide-line rounded-md border border-line">{waiting.map(row)}</ul>
            )}
            {done.length > 0 && (
              // Nothing can be done with these, so they stay out of the way.
              <details className="group mt-4">
                <summary className="flex min-h-11 cursor-pointer list-none items-center gap-2 font-semibold [&::-webkit-details-marker]:hidden">
                  <Icon name="chevronRight" size={16} className="transition-transform group-open:rotate-90" />
                  {fmt(t.invitesDone, { n: done.length })}
                </summary>
                <ul className="mt-2 divide-y divide-line rounded-md border border-line">{done.map(row)}</ul>
              </details>
            )}
            {list.hasNextPage && (
              <Button
                className="mt-4"
                loading={list.isFetchingNextPage}
                onClick={() => void list.fetchNextPage()}
              >
                {t.invitesMore}
              </Button>
            )}
          </>
        )}
      </div>
      <Dialog
        open={confirming !== null}
        onClose={() => setConfirming(null)}
        title={confirming ? fmt(t.inviteRevokeTitle, { code: confirming.code }) : ''}
        footer={
          <>
            <Button onClick={() => setConfirming(null)}>{t.inviteKeep}</Button>
            <Button
              variant="danger"
              loading={revoke.isPending}
              onClick={() => confirming && revoke.mutate(confirming.code)}
            >
              {t.inviteRevokeConfirm}
            </Button>
          </>
        }
      >
        <p className="text-ink-2">{t.inviteRevokeBody}</p>
      </Dialog>
    </Panel>
  );
}

function InviteRow({
  invite,
  onCopy,
  onRevoke,
}: {
  invite: Invite;
  onCopy: (what: 'link' | 'code') => void;
  onRevoke: () => void;
}) {
  const pending = invite.status === 'PENDING';
  const when =
    invite.status === 'USED' && invite.usedAt
      ? fmt(t.inviteUsed, { date: formatDate(invite.usedAt) })
      : fmt(pending ? t.inviteExpires : t.inviteExpired, { date: formatDate(invite.expiresAt) });
  return (
    <li className="flex flex-col gap-3 p-4 sm:flex-row sm:items-center sm:justify-between">
      <div className="min-w-0">
        <p className={cn('font-mono text-base tracking-wide', !pending && 'text-ink-3 line-through')}>
          {invite.code}
        </p>
        <p className="mt-1 text-sm text-ink-3">
          {t.inviteStatus[invite.status]} · {invite.email ?? t.inviteAnyone} · {when}
        </p>
      </div>
      {pending && (
        <div className="flex flex-wrap gap-2">
          <Button size="sm" onClick={() => onCopy('link')}>
            {t.inviteCopyLink}
          </Button>
          {canShare && (
            <Button size="sm" variant="ghost" icon="share" onClick={() => void share(invite.code)}>
              {t.inviteShare}
            </Button>
          )}
          <Button size="sm" variant="ghost" onClick={() => onCopy('code')}>
            {t.inviteCopy}
          </Button>
          <Button size="sm" variant="ghost" onClick={onRevoke}>
            {t.inviteRevoke}
          </Button>
        </div>
      )}
    </li>
  );
}
