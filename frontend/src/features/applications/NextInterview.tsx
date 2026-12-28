import { Link } from 'react-router';
import type { Application } from '@/api/applications';
import { Button, ButtonLink } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { Joined } from '@/components/ui/Joined';
import { addInterview } from '@/features/posting/calendar';
import { en } from '@/i18n/en';
import { formatWhen } from '@/lib/time';
import { nextInterview } from './interviews';

/** The one date nobody should have to look for, above the whole tracker. */
export function NextInterview({ applications }: { applications: Application[] }) {
  const next = nextInterview(applications);
  if (!next?.interviewAt) return null;
  return (
    <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 rounded-lg border border-accent bg-accent-soft px-4 py-3 text-ink">
      <Link
        to={`/postings/${next.postingId}`}
        className="press flex min-w-0 flex-1 basis-56 items-center gap-3"
      >
        <Icon name="clock" size={20} className="shrink-0" />
        <span className="min-w-0">
          <span className="block font-medium">
            {en.applications.nextInterview} {formatWhen(next.interviewAt)}
          </span>
          <span className="block truncate text-sm text-ink-2">
            <Joined parts={[next.postingTitle, next.companyName]} />
          </span>
        </span>
      </Link>
      <div className="flex flex-wrap gap-2 max-sm:ml-8">
        <Button
          size="sm"
          icon="clock"
          onClick={() =>
            addInterview({
              id: next.id,
              postingId: next.postingId,
              title: next.postingTitle ?? '',
              company: next.companyName,
              at: next.interviewAt ?? '',
              notes: next.notes ?? null,
            })
          }
        >
          {en.posting.progress.addInterview}
        </Button>
        <ButtonLink size="sm" to={`/postings/${next.postingId}?practise=1`}>
          {en.posting.progress.prepare}
        </ButtonLink>
      </div>
    </div>
  );
}
