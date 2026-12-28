import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router';
import {
  applicationsApi,
  stillWaiting,
  type Application,
  type ApproveResult,
  type BulkApprove,
} from '@/api/applications';
import { labelOf, type CursorPage } from '@/api/common';
import { qk } from '@/api/queryKeys';
import type { CvVersion } from '@/api/tailoring';
import { TailoredCvDialog } from '@/components/domain/TailoredCvDialog';
import { Button, ButtonLink } from '@/components/ui/Button';
import { HoldButton } from '@/components/ui/Craft';
import { Dialog } from '@/components/ui/Dialog';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Textarea } from '@/components/ui/Field';
import { Icon } from '@/components/ui/Icon';
import { SkeletonList } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { useTailor } from '@/features/cv-studio/useTailor';
import { en } from '@/i18n/en';
import { fmt, plural } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { messageOf } from '@/lib/http/errors';
import { formatAgeSince } from '@/lib/time';
import { putBack, useUndoable } from '@/lib/useUndoable';
import { problemCode, useBulkApprove } from './useBulkApprove';

const t = en.applications;
const isEmail = (a: Pick<Application, 'channel'>) => a.channel === 'EMAIL';

export function ReviewQueue() {
  const toast = useToast();
  const queue = useQuery({
    queryKey: qk.applications.list('PROPOSED'),
    queryFn: ({ signal }) => applicationsApi.list({ status: 'PROPOSED' }, signal),
  });
  const stats = useQuery({
    queryKey: qk.applications.stats,
    queryFn: ({ signal }) => applicationsApi.stats(signal),
  });
  const approve = useBulkApprove();
  const queryClient = useQueryClient();
  // The server attaches a CV to its application a moment after it is made, so the list is asked again.
  const [attached, setAttached] = useState<CvVersion | null>(null);
  const attach = useTailor((cv) => {
    setAttached(cv);
    for (const wait of [0, 1_500, 5_000])
      setTimeout(() => void queryClient.invalidateQueries({ queryKey: qk.applications.all }), wait);
  });
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [confirming, setConfirming] = useState(false);
  const [result, setResult] = useState<{ data: BulkApprove; apps: Map<string, Application> } | null>(null);
  const selectAllRef = useRef<HTMLInputElement>(null);

  const items = useMemo(() => queue.data?.items ?? [], [queue.data]);
  // Gmail matters only to applications that go out by e-mail; most queues have none.
  const gmail = useQuery({
    queryKey: qk.gmail,
    queryFn: ({ signal }) => applicationsApi.gmail(signal),
    enabled: items.some(isEmail),
  });
  // Drop selections that left the queue (approved elsewhere, or by the last run).
  const live = useMemo(
    () => new Set([...selected].filter((id) => items.some((a) => a.id === id))),
    [selected, items],
  );
  const chosen = items.filter((a) => live.has(a.id));
  const emails = chosen.filter(isEmail);
  // The daily cap counts emails sent; applying on a company site is not capped.
  const remaining = stats.data ? Math.max(0, stats.data.dailyCap - stats.data.approvedToday) : Infinity;
  const allSelected = items.length > 0 && live.size === items.length;
  const overCap = emails.length > remaining;
  const gmailMissing = emails.length > 0 && gmail.data !== undefined && !gmail.data.linked;

  useEffect(() => {
    if (selectAllRef.current) selectAllRef.current.indeterminate = live.size > 0 && !allSelected;
  }, [live.size, allSelected]);

  const run = (list: Application[] = chosen) => {
    setConfirming(false);
    setResult(null);
    const apps = new Map(list.map((a) => [a.id, a]));
    approve.mutate(
      list.map((a) => a.id),
      {
        onSuccess: (data) => {
          setResult({ data, apps });
          // What did not go through stays selected, ready for another try.
          setSelected(new Set(data.results.filter(stillWaiting).map((r) => r.id)));
          const done = data.results.filter((r) => r.outcome === 'SENT' || r.outcome === 'APPROVED').length;
          const problems = data.results.length - done;
          // One job names itself and carries its next step, wherever in the list it was pressed.
          const only = data.results.length === 1 && !problems ? data.results[0] : undefined;
          const app = only && (only.application ?? apps.get(only.id));
          const site = app && !isEmail(app) ? (app.applyUrl ?? app.target) : null;
          toast.show(
            problems
              ? fmt(t.resultMixed, { done, problems })
              : app?.postingTitle
                ? fmt(t.approvedResultOne, { title: app.postingTitle })
                : fmt(t.approvedResult, { n: done }),
            problems ? 'error' : 'success',
            site
              ? {
                  durationMs: 10_000,
                  action: { label: t.applyNow, onClick: () => window.open(site, '_blank', 'noopener') },
                }
              : {},
          );
        },
        onError: (e) => toast.show(messageOf(e), 'error'),
      },
    );
  };

  // One job on its own: the same steps, without ticking it first.
  const approveOne = (a: Application) => {
    setSelected(new Set([a.id]));
    if (isEmail(a)) setConfirming(true);
    else run([a]);
  };

  if (queue.isPending) return <SkeletonList rows={3} />;
  if (queue.isError) return <ErrorState error={queue.error} onRetry={() => void queue.refetch()} />;

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="max-w-prose text-ink-2">{t.queueLede}</p>
        {stats.data && (
          <p className={remaining === 0 ? 'text-sm font-medium text-warm' : 'text-sm text-ink-2'}>
            {remaining === 0
              ? t.capReached
              : fmt(t.cap, { used: stats.data.approvedToday, cap: stats.data.dailyCap })}
          </p>
        )}
      </div>

      {result && <ApproveResults result={result.data} apps={result.apps} onDismiss={() => setResult(null)} />}

      {items.length === 0 ? (
        <EmptyState
          icon="briefcase"
          body={t.queueEmpty}
          action={
            <ButtonLink to="/matches?band=HOT" size="sm">
              {t.queueEmptyAction}
            </ButtonLink>
          }
        />
      ) : (
        <div className="rounded-lg border border-line bg-surface">
          <div className="flex flex-wrap items-center gap-3 border-b border-line px-4 py-3">
            <label className="flex items-center gap-2.5 text-sm font-medium">
              <input
                ref={selectAllRef}
                type="checkbox"
                className="size-4 accent-[var(--accent)]"
                checked={allSelected}
                onChange={(e) => {
                  setSelected(e.target.checked ? new Set(items.map((a) => a.id)) : new Set());
                }}
              />
              {t.selectAll}
            </label>
            <span className="text-sm text-ink-3" aria-live="polite">
              {approve.isPending
                ? fmt(t.approving, { n: chosen.length })
                : live.size > 0
                  ? fmt(t.selectedCount, { n: live.size })
                  : ''}
            </span>
            {live.size > 0 && (
              <Button
                className="ml-auto"
                size="sm"
                variant="primary"
                icon="check"
                disabled={overCap || approve.isPending}
                loading={approve.isPending}
                onClick={() => {
                  // Emails go out the moment they are approved: confirm the exact list first.
                  if (emails.length > 0) setConfirming(true);
                  else run();
                }}
              >
                {emails.length > 0 ? fmt(t.approveAndSend, { n: live.size }) : t.approveSelected}
              </Button>
            )}
          </div>
          {overCap && (
            <p role="alert" className="border-b border-line px-4 py-2 text-sm text-warm">
              {plural(remaining, t.overCapOne, t.overCap)}
            </p>
          )}
          {gmailMissing && (
            <p role="alert" className="border-b border-line px-4 py-2 text-sm text-warm">
              {t.gmailMissing}{' '}
              <Link
                to="/settings#gmail"
                className="font-medium text-accent-strong underline underline-offset-2"
              >
                {t.connectGmail}
              </Link>
            </p>
          )}
          <ul className="divide-y divide-line">
            {items.map((a) => (
              <QueueRow
                key={a.id}
                app={a}
                busy={approve.isPending || (isEmail(a) && remaining === 0)}
                onApprove={() => approveOne(a)}
                onAttach={() => attach.mutate(a.postingId)}
                attaching={attach.isPending && attach.variables === a.postingId}
                checked={live.has(a.id)}
                onCheck={(on) => {
                  const next = new Set(live);
                  if (on) next.add(a.id);
                  else next.delete(a.id);
                  setSelected(next);
                }}
              />
            ))}
          </ul>
        </div>
      )}

      <Dialog
        open={confirming}
        onClose={() => setConfirming(false)}
        title={plural(emails.length, t.confirmSendTitleOne, t.confirmSendTitle)}
        footer={
          <>
            <Button onClick={() => setConfirming(false)}>{en.app.cancel}</Button>
            {/* Hold to confirm: these emails leave from the user's Gmail, so a stray tap must not send them. */}
            <HoldButton
              icon="send"
              label={plural(emails.length, t.confirmSendOne, t.confirmSend)}
              holdingLabel={t.holdToSend}
              onConfirm={() => run()}
            />
          </>
        }
      >
        <p className="mb-3">{t.confirmSendBody}</p>
        <ul className="flex flex-col gap-1 text-sm">
          {emails.map((a) => (
            <li key={a.id}>
              <span className="font-medium text-ink">{a.postingTitle ?? a.postingId}</span>
              {a.target && <span className="text-ink-3"> → {a.target}</span>}
            </li>
          ))}
        </ul>
        {chosen.length > emails.length && (
          <p className="mt-3 text-sm text-ink-2">
            {plural(chosen.length - emails.length, t.confirmSendOthersOne, t.confirmSendOthers)}
          </p>
        )}
      </Dialog>
      <TailoredCvDialog cv={attached} onClose={() => setAttached(null)} />
    </div>
  );
}

function QueueRow({
  app: a,
  busy,
  onApprove,
  onAttach,
  attaching,
  checked,
  onCheck,
}: {
  app: Application;
  busy: boolean;
  onApprove: () => void;
  /** Fits a CV to the job and attaches it; only asked of email applications without one. */
  onAttach: () => void;
  attaching: boolean;
  checked: boolean;
  onCheck: (on: boolean) => void;
}) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [editing, setEditing] = useState(false);
  const [note, setNote] = useState(a.coverNote ?? '');
  const undoable = useUndoable();
  const editQueue = (fn: (items: Application[]) => Application[]) =>
    queryClient.setQueryData<CursorPage<Application>>(qk.applications.list('PROPOSED'), (old) =>
      old ? { ...old, items: fn(old.items) } : old,
    );
  // The row leaves at once, and only reaches the server once Undo has gone. Not a mutation of this row,
  // which is no longer on the page by then.
  const skip = () => {
    const at = queryClient
      .getQueryData<CursorPage<Application>>(qk.applications.list('PROPOSED'))
      ?.items.findIndex((x) => x.id === a.id);
    undoable({
      message: t.skipped,
      apply: () => editQueue((items) => items.filter((x) => x.id !== a.id)),
      revert: () => editQueue((items) => putBack(items, a, at ?? 0)),
      commit: () => {
        applicationsApi
          .skip(a.id)
          .catch((e: unknown) => {
            toast.show(messageOf(e), 'error');
          })
          .finally(() => void queryClient.invalidateQueries({ queryKey: qk.applications.all }));
      },
    });
  };
  const saveNote = useMutation({
    mutationFn: () => applicationsApi.updateCoverNote(a.id, note.trim()),
    onSuccess: (updated) => {
      queryClient.setQueryData<CursorPage<Application>>(qk.applications.list('PROPOSED'), (old) =>
        old ? { ...old, items: old.items.map((x) => (x.id === updated.id ? updated : x)) } : old,
      );
      setEditing(false);
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  const title = a.postingTitle ?? a.postingId;

  return (
    // On a phone the actions drop under the text, so the title and address get the full width.
    <li className="grid grid-cols-[auto_minmax(0,1fr)] items-start gap-x-3 gap-y-1 px-4 py-3 sm:grid-cols-[auto_minmax(0,1fr)_auto]">
      <input
        type="checkbox"
        className="mt-1 size-4 shrink-0 accent-[var(--accent)]"
        aria-label={`${title}, ${a.companyName ?? ''}`}
        checked={checked}
        onChange={(e) => onCheck(e.target.checked)}
      />
      <div className="min-w-0 flex-1">
        <Link to={`/postings/${a.postingId}`} className="font-medium text-ink hover:underline">
          {title}
        </Link>
        <p className="flex flex-wrap gap-x-3 text-sm text-ink-2">
          {a.companyName && <span>{a.companyName}</span>}
          <span>{fmt(t.viaChannel, { channel: labelOf(t.channels, a.channel ?? 'UNKNOWN') ?? '' })}</span>
          {isEmail(a) && a.target && <span className="text-ink-3">{a.target}</span>}
          <span className="text-ink-3">{formatAgeSince(a.createdAt)}</span>
          {a.proposedBy && <span className="text-ink-3">{t.proposedBy[a.proposedBy]}</span>}
        </p>
        {isEmail(a) && !a.cvVersionId && <p className="mt-1 text-sm text-warm">{t.needsCv}</p>}
        {editing ? (
          <form
            className="mt-2 flex flex-col gap-2"
            onSubmit={(e) => {
              e.preventDefault();
              saveNote.mutate();
            }}
          >
            <Textarea
              aria-label={fmt(t.coverNoteFor, { title })}
              rows={3}
              value={note}
              autoFocus
              onChange={(e) => setNote(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Escape') {
                  setNote(a.coverNote ?? '');
                  setEditing(false);
                }
              }}
            />
            <div className="flex gap-2">
              <Button type="submit" size="sm" variant="primary" loading={saveNote.isPending}>
                {t.saveNote}
              </Button>
              <Button
                size="sm"
                variant="ghost"
                onClick={() => {
                  setNote(a.coverNote ?? '');
                  setEditing(false);
                }}
              >
                {en.app.cancel}
              </Button>
            </div>
          </form>
        ) : (
          a.coverNote && <p className="mt-1 line-clamp-2 text-sm text-ink-3">{a.coverNote}</p>
        )}
      </div>
      {!editing && (
        <div className="col-start-2 mt-1 -ml-2 flex flex-wrap gap-1 sm:col-start-3 sm:row-start-1 sm:ml-0 sm:justify-end">
          {isEmail(a) && !a.cvVersionId ? (
            // Approving it could only end in a refusal, so the row does the step that comes first.
            <Button size="sm" icon="file" className="mr-1 max-sm:ml-2" loading={attaching} onClick={onAttach}>
              {t.addCv}
            </Button>
          ) : (
            <Button
              size="sm"
              icon="check"
              className="mr-1 max-sm:ml-2"
              disabled={busy}
              aria-label={fmt(t.approveOne, { title, company: a.companyName ?? '' })}
              onClick={onApprove}
            >
              {t.approve}
            </Button>
          )}
          <Button size="sm" variant="ghost" className="max-sm:px-2.5" onClick={() => setEditing(true)}>
            {a.coverNote ? t.editNote : t.addNote}
          </Button>
          <Button size="sm" variant="ghost" className="max-sm:px-2.5" onClick={skip}>
            {t.skip}
          </Button>
        </div>
      )}
    </li>
  );
}

/** One line per application from the last approval run, with the next step where there is one. */
function ApproveResults({
  result,
  apps,
  onDismiss,
}: {
  result: BulkApprove;
  apps: Map<string, Application>;
  onDismiss: () => void;
}) {
  return (
    <section
      aria-label={t.resultsTitle}
      className="flex flex-col gap-2 rounded-lg border border-line bg-surface p-4"
      aria-live="polite"
    >
      <div className="flex items-center justify-between gap-3">
        <h2 className="font-sans text-base font-semibold tracking-normal">{t.resultsTitle}</h2>
        <Button size="sm" variant="ghost" onClick={onDismiss}>
          {en.app.close}
        </Button>
      </div>
      <ul className="flex flex-col gap-2 text-sm">
        {result.results.map((r) => (
          <ResultLine key={r.id} r={r} app={r.application ?? apps.get(r.id)} />
        ))}
      </ul>
    </section>
  );
}

function ResultLine({ r, app }: { r: ApproveResult; app: Application | undefined }) {
  const title = app?.postingTitle ?? r.id;
  const good = r.outcome === 'SENT' || r.outcome === 'APPROVED' || r.outcome === 'UNCHANGED';
  const code = problemCode(r.type);
  const applyUrl = app?.applyUrl ?? (app && !isEmail(app) ? app.target : null);
  return (
    <li className="flex items-start gap-2">
      <Icon
        name={good ? 'check' : 'info'}
        size={16}
        className={cn('mt-0.5 shrink-0', good ? 'text-success' : 'text-warm')}
      />
      <span className="min-w-0">
        <span className="font-medium text-ink">{title}</span>
        <span className="text-ink-2">
          {' '}
          {r.outcome === 'SENT'
            ? fmt(t.outcomes.SENT ?? '{target}', { target: app?.target ?? '' })
            : ((t.outcomes as Record<string, string | undefined>)[r.outcome] ?? r.detail ?? r.outcome)}
        </span>
        {r.outcome === 'APPROVED' && applyUrl && (
          <>
            {' '}
            <a
              href={applyUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center gap-1 font-medium text-accent-strong hover:underline"
            >
              {t.applyNow}
              <Icon name="external" size={12} />
            </a>
          </>
        )}
        {r.outcome === 'BLOCKED' && r.detail && <span className="text-ink-3"> {r.detail}</span>}
        {r.outcome === 'BLOCKED' && code === 'gmail-not-linked' && (
          <>
            {' '}
            <Link
              to="/settings#gmail"
              className="font-medium text-accent-strong underline underline-offset-2"
            >
              {t.connectGmail}
            </Link>
          </>
        )}
      </span>
    </li>
  );
}
