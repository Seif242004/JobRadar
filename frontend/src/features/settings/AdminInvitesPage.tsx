import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { identityApi, type Invite } from '@/api/identity';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { Dialog } from '@/components/ui/Dialog';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Field, Input, Select } from '@/components/ui/Field';
import { Page, Panel } from '@/components/ui/Page';
import { Skeleton } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { settings as settingsText } from '@/i18n/settings';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { messageOf } from '@/lib/http/errors';
import { formatDate } from '@/lib/time';

const t = settingsText;
const DAY_CHOICES = [1, 7, 14, 30, 90] as const;

/** Admin view: create one-time invite codes, copy them, and revoke the ones nobody used. */
export function AdminInvitesPage() {
  const me = useQuery({ queryKey: qk.me, queryFn: ({ signal }) => identityApi.me(signal) });
  return (
    <Page title={t.invitesTitle} lede={t.invitesLede}>
      {me.isPending ? (
        <Skeleton className="h-40" />
      ) : me.data?.roles.includes('ADMIN') ? (
        <div className="flex flex-col gap-6">
          <CreateInvite />
          <InviteList />
        </div>
      ) : (
        <EmptyState body={t.invitesAdminOnly} />
      )}
    </Page>
  );
}

/** The sign-up page with the code already filled in. */
const inviteLink = (code: string) =>
  new URL(`${import.meta.env.BASE_URL}join?invite=${encodeURIComponent(code)}`, window.location.origin).href;

async function copyInvite(code: string, what: 'link' | 'code', toast: ReturnType<typeof useToast>) {
  try {
    await navigator.clipboard.writeText(what === 'link' ? inviteLink(code) : code);
    toast.show(what === 'link' ? t.inviteLinkCopied : t.inviteCopied, 'success');
  } catch {
    toast.show(t.inviteCopyFailed, 'error');
  }
}

function CreateInvite() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [email, setEmail] = useState('');
  const [days, setDays] = useState(7);
  const [created, setCreated] = useState<string | null>(null);
  const create = useMutation({
    mutationFn: () => identityApi.createInvite({ email: email.trim() || undefined, expiresInDays: days }),
    onSuccess: (invite) => {
      setCreated(invite.code);
      setEmail('');
      void queryClient.invalidateQueries({ queryKey: qk.invites });
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  return (
    <Panel aria-labelledby="invite-new-title" className="p-5 md:p-6">
      <h2 id="invite-new-title" className="text-xl font-semibold">
        {t.inviteNew}
      </h2>
      <form
        className="mt-5 grid gap-4 sm:grid-cols-[1fr_auto] sm:items-start"
        noValidate
        onSubmit={(e) => {
          e.preventDefault();
          create.mutate();
        }}
      >
        <Field label={t.inviteEmail} hint={t.inviteEmailHint}>
          <Input type="email" autoComplete="off" value={email} onChange={(e) => setEmail(e.target.value)} />
        </Field>
        <Field label={t.inviteDays} className="sm:w-40">
          <Select value={String(days)} onChange={(e) => setDays(Number(e.target.value))}>
            {DAY_CHOICES.map((n) => (
              <option key={n} value={n}>
                {fmt(t.inviteDayCount, { n })}
              </option>
            ))}
          </Select>
        </Field>
        <div className="sm:col-span-2">
          <Button type="submit" variant="primary" icon="plus" loading={create.isPending}>
            {t.inviteCreate}
          </Button>
        </div>
      </form>
      {created && (
        <div
          role="status"
          className="mt-5 flex flex-col gap-3 rounded-md border border-line bg-raised p-4 sm:flex-row sm:items-center sm:justify-between"
        >
          <p className="text-ink-2">{fmt(t.inviteCreated, { code: created })}</p>
          <Button size="sm" variant="primary" onClick={() => void copyInvite(created, 'link', toast)}>
            {t.inviteCopyLink}
          </Button>
        </div>
      )}
    </Panel>
  );
}

function InviteList() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const list = useQuery({
    queryKey: qk.invites,
    queryFn: ({ signal }) => identityApi.invites(undefined, signal),
  });
  const [confirming, setConfirming] = useState<Invite | null>(null);
  const revoke = useMutation({
    mutationFn: (code: string) => identityApi.revokeInvite(code),
    onSuccess: (_, code) => {
      setConfirming(null);
      toast.show(fmt(t.inviteRevoked, { code }), 'success');
      void queryClient.invalidateQueries({ queryKey: qk.invites });
    },
    onError: (e) => {
      setConfirming(null);
      toast.show(messageOf(e), 'error');
    },
  });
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
        ) : list.data.items.length === 0 ? (
          <EmptyState body={t.invitesEmpty} />
        ) : (
          <ul className="divide-y divide-line rounded-md border border-line">
            {list.data.items.map((invite) => (
              <InviteRow
                key={invite.code}
                invite={invite}
                onCopy={(what) => void copyInvite(invite.code, what, toast)}
                onRevoke={() => setConfirming(invite)}
              />
            ))}
          </ul>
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
