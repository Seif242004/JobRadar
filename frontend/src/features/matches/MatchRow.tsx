import { Link } from 'react-router';
import type { MatchSummary } from '@/api/matching';
import { BandMark } from '@/components/domain/BandMark';
import { FitScore } from '@/components/domain/FitScore';
import { TrustBadge } from '@/components/domain/TrustBadge';
import { Icon } from '@/components/ui/Icon';
import { en } from '@/i18n/en';
import { formatAge } from '@/lib/time';

/** One match in a list: fit, title, where, how fresh, and the one-line reason from the ranker. */
export function MatchRow({ match, showBand = false }: { match: MatchSummary; showBand?: boolean }) {
  return (
    <Link
      to={`/postings/${match.postingId}`}
      className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 px-4 py-4 hover:bg-raised sm:grid-cols-[auto_1fr_auto] md:px-5"
    >
      <FitScore fit={match.fitScore} className="row-span-2 mt-0.5" />
      <div className="min-w-0">
        <h3 className="truncate font-sans text-base font-semibold tracking-normal text-ink">{match.title}</h3>
        <p className="flex flex-wrap gap-x-3 text-sm text-ink-2">
          <span>{match.companyName}</span>
          {match.location && <span>{match.location}</span>}
          {match.remotePolicy && <span>{en.remote[match.remotePolicy]}</span>}
        </p>
      </div>
      <div className="col-start-2 flex flex-wrap items-center gap-x-3 gap-y-1 text-sm sm:col-start-3 sm:row-start-1 sm:justify-end">
        <time className="text-ink-3 tabular" dateTime={`PT${Math.round(match.ageMinutes)}M`}>
          {formatAge(match.ageMinutes)}
        </time>
        {showBand && <BandMark band={match.band} />}
      </div>
      {match.reason && (
        <p className="col-start-2 line-clamp-2 text-sm text-ink-2 sm:col-span-2">{match.reason}</p>
      )}
      {(match.trust.flags.length > 0 || match.saved || match.cvReady) && (
        <div className="col-start-2 flex flex-wrap gap-x-4 gap-y-1 text-sm sm:col-span-2">
          <TrustBadge trust={match.trust} />
          {match.saved && (
            <span className="inline-flex items-center gap-1 text-ink-2">
              <Icon name="bookmark" size={14} />
              {en.matches.saved}
            </span>
          )}
          {match.cvReady && (
            <span className="inline-flex items-center gap-1 text-ink-2">
              <Icon name="file" size={14} />
              {en.matches.cvReady}
            </span>
          )}
        </div>
      )}
    </Link>
  );
}
