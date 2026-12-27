import { Link } from 'react-router';
import type { Application } from '@/api/applications';
import { Icon } from '@/components/ui/Icon';
import { Joined } from '@/components/ui/Joined';
import { en } from '@/i18n/en';
import { formatWhen } from '@/lib/time';
import { nextInterview } from './interviews';

/** The one date nobody should have to look for, above the whole tracker. */
export function NextInterview({ applications }: { applications: Application[] }) {
  const next = nextInterview(applications);
  if (!next?.interviewAt) return null;
  return (
    <Link
      to={`/postings/${next.postingId}`}
      className="press flex items-center gap-3 rounded-lg border border-accent bg-accent-soft px-4 py-3 text-ink"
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
  );
}
