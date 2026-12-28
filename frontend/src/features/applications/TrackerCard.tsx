import type { ReactNode } from 'react';
import { Link } from 'react-router';
import { nextStatuses, type Application, type ApplicationStatus } from '@/api/applications';
import { labelOf } from '@/api/common';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { Joined } from '@/components/ui/Joined';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { formatAgeSince, formatWhen } from '@/lib/time';

const t = en.applications;

export interface CardProps {
  app: Application;
  onMove: (id: string, s: ApplicationStatus) => void;
  onRetry: (id: string) => void;
  retrying: boolean;
}

/** One application: the job, how old its stage is, and the next step. */
export function Card({ app, onMove, onRetry, retrying, grip }: CardProps & { grip?: ReactNode }) {
  const title = app.postingTitle ?? app.postingId;
  const moves = nextStatuses(app);
  const applyUrl = app.applyUrl ?? (app.channel !== 'EMAIL' ? app.target : null);
  const sendProblem =
    app.status === 'APPROVED' && (app.sendState === 'FAILED' || app.sendState === 'UNCERTAIN');
  const age = formatAgeSince(app.updatedAt ?? app.createdAt);
  // On the phone's list the stage menu sits beside the job, so more of them fit on a screen.
  const move = moves.length > 0 && (
    <>
      <label className="sr-only" htmlFor={`move-${app.id}`}>
        {fmt(t.moveCard, { title })}
      </label>
      <select
        id={`move-${app.id}`}
        className={cn(
          'select h-8 rounded-sm border border-line bg-surface pr-8 pl-3 text-sm text-ink-2 pointer-coarse:h-11 pointer-coarse:text-base',
          !grip && 'w-32 shrink-0',
        )}
        value=""
        onChange={(e) => {
          if (e.target.value) onMove(app.id, e.target.value as ApplicationStatus);
        }}
      >
        <option value="">{t.moveTo}</option>
        {moves.map((s) => (
          <option key={s} value={s}>
            {s === 'SENT' ? t.confirmSent : t.statuses[s]}
          </option>
        ))}
      </select>
    </>
  );
  return (
    <article className="flex flex-col gap-2 rounded-md border border-line bg-surface p-3 text-sm">
      <div className={cn('flex gap-2', grip ? 'items-start' : 'items-center')}>
        {grip}
        <div className="min-w-0 flex-1">
          <Link
            to={`/postings/${app.postingId}`}
            dir="auto"
            className="block font-medium text-ink hover:underline"
          >
            {title}
          </Link>
          {grip ? (
            <>
              <p className="text-ink-2">{app.companyName}</p>
              <p className="text-ink-3">{age}</p>
            </>
          ) : (
            <p className="truncate text-ink-2">
              <Joined parts={[app.companyName, age]} />
            </p>
          )}
        </div>
        {!grip && move}
      </div>
      {app.interviewAt && app.status === 'INTERVIEW' && (
        <p className="flex items-center gap-1.5 text-ink">
          <Icon name="clock" size={14} className="shrink-0" />
          {fmt(t.interviewAt, { when: formatWhen(app.interviewAt) })}
        </p>
      )}
      {app.notes && (
        <p dir="auto" className="line-clamp-2 border-l-2 border-line-strong pl-2 text-ink-2">
          <span className="sr-only">{t.hasNotes}: </span>
          {app.notes}
        </p>
      )}
      {app.status === 'APPROVED' && app.sendState && app.sendState !== 'SENT' && (
        <p className={cn('text-sm', sendProblem ? 'text-warm' : 'text-ink-2')}>
          {labelOf(t.sendStates, app.sendState)}
          {app.sendState === 'FAILED' && app.lastSendError && (
            <span className="block text-ink-3">{app.lastSendError}</span>
          )}
        </p>
      )}
      {app.status === 'APPROVED' && app.sendState === 'FAILED' && (
        <Button size="sm" icon="send" loading={retrying} onClick={() => onRetry(app.id)}>
          {t.retrySend}
        </Button>
      )}
      {app.status === 'APPROVED' && app.sendState === 'UNCERTAIN' && (
        <Button size="sm" icon="check" onClick={() => onMove(app.id, 'SENT')}>
          {t.confirmSent}
        </Button>
      )}
      {app.status === 'APPROVED' && app.channel !== 'EMAIL' && applyUrl && (
        <a
          href={applyUrl}
          target="_blank"
          rel="noopener noreferrer"
          className="inline-flex items-center gap-1 font-medium text-accent-strong hover:underline"
        >
          {t.applyNow}
          <Icon name="external" size={12} />
        </a>
      )}
      {grip && move}
    </article>
  );
}
