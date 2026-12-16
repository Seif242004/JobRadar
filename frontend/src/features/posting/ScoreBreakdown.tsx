import type { MatchDetail } from '@/api/matching';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';

const t = en.posting;

/**
 * The blend behind a fit score. Each signal is a row: the track is the signal's value (0-1), the
 * filled part is its contribution (value × weight), so the filled parts add up to the score.
 */
export function ScoreBreakdown({ match }: { match: MatchDetail }) {
  const { signals, bestBullets, matchedKeywords, missingKeywords } = match.explanation;
  const totalWeight = signals.reduce((s, x) => s + x.weight, 0) || 1;
  return (
    <section aria-labelledby="why-score" className="flex flex-col gap-5">
      <div>
        <h2 id="why-score" className="text-xl font-semibold">
          {t.whyScore}
        </h2>
        {match.reason && <p className="mt-1 max-w-prose text-ink-2">{match.reason}</p>}
      </div>

      {signals.length > 0 && (
        <div className="flex flex-col gap-3">
          <ul className="flex flex-col gap-3">
            {signals.map((s) => {
              const share = s.weight / totalWeight;
              const pct = Math.round(s.value * 100);
              return (
                <li
                  key={s.key}
                  className="grid grid-cols-[minmax(7rem,10rem)_1fr_auto] items-center gap-3 text-sm"
                >
                  <span className="text-ink">{s.label}</span>
                  <span
                    className="relative h-2.5 overflow-hidden rounded-full bg-raised"
                    role="meter"
                    aria-label={s.label}
                    aria-valuemin={0}
                    aria-valuemax={100}
                    aria-valuenow={pct}
                  >
                    {/* value of the signal */}
                    <span
                      className="absolute inset-y-0 left-0 rounded-full bg-line-strong"
                      style={{ width: `${pct}%` }}
                    />
                    {/* its weighted contribution */}
                    <span
                      className="absolute inset-y-0 left-0 rounded-full bg-accent"
                      style={{ width: `${s.value * share * 100}%` }}
                    />
                  </span>
                  <span className="text-ink-3 tabular">
                    {pct} <span className="sr-only">,</span>
                    <span className="ml-1">{fmt(t.weight, { n: Math.round(share * 100) })}</span>
                  </span>
                </li>
              );
            })}
          </ul>
          <p className="text-sm text-ink-3">{t.blendNote}</p>
        </div>
      )}

      {bestBullets.length > 0 && (
        <div>
          <h3 className="mb-2 font-sans text-base font-semibold tracking-normal">{t.bestBullets}</h3>
          <ul className="flex flex-col divide-y divide-line rounded-md border border-line">
            {bestBullets.map((b) => (
              <li key={b.bulletId} className="flex items-start gap-3 px-3 py-2.5 text-sm">
                <span className="mt-0.5 w-10 shrink-0 text-right font-semibold text-accent-strong tabular">
                  {Math.round(b.similarity * 100)}%
                </span>
                <span className="text-ink-2">{b.text}</span>
              </li>
            ))}
          </ul>
        </div>
      )}

      {(matchedKeywords.length > 0 || missingKeywords.length > 0) && (
        <dl className="grid gap-3 text-sm sm:grid-cols-2">
          {matchedKeywords.length > 0 && (
            <div>
              <dt className="font-medium text-ink">{t.matched}</dt>
              <dd className="text-ink-2">{matchedKeywords.join(', ')}</dd>
            </div>
          )}
          {missingKeywords.length > 0 && (
            <div>
              <dt className="font-medium text-ink">{t.missing}</dt>
              <dd className="text-ink-2">{missingKeywords.join(', ')}</dd>
            </div>
          )}
        </dl>
      )}
    </section>
  );
}
