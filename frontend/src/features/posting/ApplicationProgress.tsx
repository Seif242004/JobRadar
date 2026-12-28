import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useId, useState } from 'react';
import { applicationsApi, nextStatuses, type Application, type ApplicationStatus } from '@/api/applications';
import { labelOf } from '@/api/common';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { Select } from '@/components/ui/Field';
import { Panel } from '@/components/ui/Page';
import { useToast } from '@/components/ui/toastContext';
import { FollowUpDialog } from '@/features/applications/FollowUpDialog';
import type { MessageKind } from '@/features/applications/followUpMessage';
import { useUndoMove } from '@/features/applications/useUndoMove';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { messageOf } from '@/lib/http/errors';
import { formatDate } from '@/lib/time';
import { AppliedOn } from './AppliedOn';
import { ApplicationNotes, InterviewTime } from './ApplicationNotes';

const t = en.posting.progress;
const words = en.applications;

/** Notes the server writes for itself; the stage beside them already says it. */
const OWN_NOTES = new Set(['skipped']);

/**
 * Where an application stands and how it got there, on the job's own page: what happened when, the next
 * stage in one tap, and the follow-up message while no answer has come.
 */
export function ApplicationProgress({ postingId }: { postingId: string }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const id = useId();
  const undoMove = useUndoMove();
  const [writing, setWriting] = useState<MessageKind | 'waiting' | null>(null);
  // The apply button asks for this already; both read the same answer.
  const tracked = useQuery({
    queryKey: qk.applications.forPosting(postingId),
    queryFn: ({ signal }) => applicationsApi.forPosting(postingId, signal),
  });
  const app = tracked.data ?? null;
  const shown = app !== null && app.status !== 'PROPOSED';
  const detail = useQuery({
    queryKey: qk.applications.detail(app?.id ?? ''),
    queryFn: ({ signal }) => applicationsApi.get(app?.id ?? '', signal),
    enabled: shown,
  });
  const move = useMutation({
    mutationFn: (status: ApplicationStatus) => applicationsApi.setStatus(app?.id ?? '', status),
    onSuccess: (updated: Application) => {
      queryClient.setQueryData(qk.applications.forPosting(postingId), updated);
      toast.show(
        fmt(words.moved, { status: words.statuses[updated.status] }),
        'success',
        undoMove.action(updated),
      );
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
    onSettled: () => void queryClient.invalidateQueries({ queryKey: qk.applications.all }),
  });
  if (!shown) return null;
  const moves = nextStatuses(app);
  const steps = detail.data?.history ?? [];
  // Missing, not null, on a server that cannot keep notes or take a change back.
  const keeps = app.notes !== undefined;
  const lastByHand = steps.length > 1 && steps.at(-1)?.actor === 'USER' && app.status !== 'APPROVED';
  const waiting = app.status === 'SENT' || app.status === 'APPLIED_MANUALLY';
  const met = app.interviewAt ? Date.parse(app.interviewAt) < Date.now() : false;
  // The one message each stage calls for.
  const kind: MessageKind | null =
    app.status === 'REPLIED'
      ? 'reply'
      : app.status === 'INTERVIEW' && met
        ? 'thanks'
        : app.status === 'OFFER'
          ? 'offer'
          : app.status === 'REJECTED'
            ? 'feedback'
            : null;
  return (
    <Panel className="flex flex-col gap-4 p-5" aria-labelledby={`${id}-title`}>
      <h2 id={`${id}-title`} className="font-sans text-base font-semibold tracking-normal">
        {t.title}
      </h2>
      {steps.length > 0 && (
        <ol aria-label={t.steps} className="flex flex-col">
          {steps.map((s, i) => {
            const last = i === steps.length - 1;
            return (
              <li key={`${s.to}-${s.occurredAt}`} className="flex gap-3 text-sm">
                <span aria-hidden className="flex flex-col items-center">
                  <span
                    className={cn(
                      'mt-1.5 size-2 shrink-0 rounded-full',
                      last ? 'bg-accent' : 'bg-line-strong',
                    )}
                  />
                  {!last && <span className="my-1 w-px flex-1 bg-line-strong" />}
                </span>
                <span className={cn('min-w-0 flex-1', !last && 'pb-3')}>
                  <span className="flex items-baseline justify-between gap-3">
                    <span className={last ? 'font-medium text-ink' : 'text-ink-2'}>
                      {labelOf(words.statuses, s.to) ?? s.to}
                    </span>
                    <time dateTime={s.occurredAt} className="figure shrink-0 text-xs text-ink-3">
                      {formatDate(s.occurredAt)}
                    </time>
                  </span>
                  {s.note && !OWN_NOTES.has(s.note) && (
                    <span dir="auto" className="block text-ink-3">
                      {s.note}
                    </span>
                  )}
                </span>
              </li>
            );
          })}
        </ol>
      )}
      {moves.length > 0 && (
        <div className="flex flex-col gap-1.5">
          <label htmlFor={`${id}-move`} className="text-sm text-ink-2">
            {t.change}
          </label>
          <Select
            id={`${id}-move`}
            value=""
            disabled={move.isPending}
            onChange={(e) => {
              if (e.target.value) move.mutate(e.target.value as ApplicationStatus);
            }}
          >
            <option value="">{t.choose}</option>
            {moves.map((s) => (
              <option key={s} value={s}>
                {s === 'SENT' ? words.confirmSent : words.statuses[s]}
              </option>
            ))}
          </Select>
        </div>
      )}
      {waiting && (
        <Button size="sm" icon="pen" className="w-fit" onClick={() => setWriting('waiting')}>
          {t.followUp}
        </Button>
      )}
      {app.status === 'OFFER' && (
        <div className="flex flex-col gap-1.5">
          <h3 className="font-sans text-sm font-medium tracking-normal text-ink">{t.offerTitle}</h3>
          <ul className="flex list-disc flex-col gap-1 pl-5 text-sm text-ink-2">
            {t.offerChecks.map((c) => (
              <li key={c}>{c}</li>
            ))}
          </ul>
        </div>
      )}
      {kind && (
        <Button size="sm" icon="pen" className="w-fit" onClick={() => setWriting(kind)}>
          {words.followUpMessage.kinds[kind].action}
        </Button>
      )}
      {keeps && app.status === 'APPLIED_MANUALLY' && <AppliedOn key={app.sentAt} app={app} />}
      {keeps && (app.status === 'INTERVIEW' || app.interviewAt) && (
        <InterviewTime key={app.interviewAt} app={app} />
      )}
      {keeps && <ApplicationNotes app={app} />}
      {keeps && lastByHand && app.status !== 'SENT' && (
        <Button
          size="sm"
          variant="ghost"
          icon="retry"
          className="w-fit"
          onClick={() => undoMove.undo(app.id)}
        >
          {t.undo}
        </Button>
      )}
      <FollowUpDialog
        about={
          writing
            ? {
                kind: writing === 'waiting' ? undefined : writing,
                title: app.postingTitle ?? '',
                company: app.companyName,
                sentAt: app.sentAt ?? app.createdAt,
              }
            : null
        }
        to={app.channel === 'EMAIL' ? (app.target ?? '') : ''}
        onClose={() => setWriting(null)}
      />
    </Panel>
  );
}
