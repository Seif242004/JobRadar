import { SIGNAL_KEYS, type MatchDetail } from '@/api/matching';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';

const t = en.posting;

/**
 * The blend behind a fit score. Each signal (0-100) is a row whose bar is the signal's value, with
 * its weight beside it. Showing the weighted part as the bar made a 100 look short, so the weight is
 * text only. Weights are the ones the scorer used (renormalised when a signal did not run).
 */
export function ScoreBreakdown({
  match,
  keywords,
}: {
  match: MatchDetail;
  /** From the newest READY tailored CV: the match itself does not carry keywords. */
  keywords?: { matched: string[]; missing: string[] } | undefined;
}) {
  const explanation = match.explanation;
  const signals = explanation?.signals ?? {};
  const weights = explanation?.weights ?? explanation?.configuredWeights ?? {};
  const rows = SIGNAL_KEYS.flatMap((key) => {
    const value = signals[key];
    if (value === null || value === undefined) return [];
    return [{ key, value, weight: weights[key] ?? 0 }];
  });
  const totalWeight = rows.reduce((s, x) => s + x.weight, 0) || 1;
  const bestBullets = explanation?.bestBullets ?? [];
  // A part whose bar is right above was scored, if only by its starting value.
  const degraded = (explanation?.degraded ?? []).filter(
    (d) => !rows.some((r) => r.key === d.split(':', 1)[0]),
  );
  const reason = match.reason ?? explanation?.reason;
  const matched = keywords?.matched ?? [];
  const missing = keywords?.missing ?? [];

  return (
    <section aria-labelledby="why-score" className="flex flex-col gap-5">
      <div>
        <h2 id="why-score" className="text-xl font-semibold">
          {t.whyScore}
        </h2>
        {reason && <p className="mt-1 max-w-prose text-ink-2">{reason}</p>}
      </div>

      {rows.length > 0 ? (
        <div className="flex flex-col gap-3">
          <ul className="flex flex-col gap-3">
            {rows.map((s) => {
              const share = s.weight / totalWeight;
              const pct = Math.round(s.value);
              const label = t.signals[s.key];
              return (
                <li
                  key={s.key}
                  // On a phone the bar gets a line of its own: beside its label it was too short to compare.
                  className="grid grid-cols-[1fr_auto] items-center gap-x-3 gap-y-1.5 text-sm sm:grid-cols-[minmax(7rem,10rem)_1fr_auto] sm:gap-3"
                >
                  <span className="text-ink">{label}</span>
                  <span
                    className="relative order-last col-span-2 h-2.5 overflow-hidden rounded-full bg-raised sm:order-none sm:col-span-1"
                    role="meter"
                    aria-label={label}
                    aria-valuemin={0}
                    aria-valuemax={100}
                    aria-valuenow={pct}
                  >
                    <span
                      className="absolute inset-y-0 left-0 rounded-full bg-accent"
                      style={{ width: `${Math.min(100, s.value)}%` }}
                    />
                  </span>
                  <span className="text-ink-3 figure">
                    {pct} <span className="sr-only">,</span>
                    <span className="ml-1">{fmt(t.weight, { n: Math.round(share * 100) })}</span>
                  </span>
                </li>
              );
            })}
          </ul>
          <p className="text-sm text-ink-3">{t.blendNote}</p>
        </div>
      ) : (
        <p className="text-sm text-ink-3">{t.notScored}</p>
      )}

      {degraded.length > 0 && (
        <p className="text-sm text-ink-3">{fmt(t.degraded, { what: signalNames(degraded) })}</p>
      )}

      {bestBullets.length > 0 && (
        <div>
          <h3 className="mb-2 font-sans text-base font-semibold tracking-normal">{t.bestBullets}</h3>
          <ul className="flex flex-col divide-y divide-line rounded-md border border-line">
            {bestBullets.map((b) => (
              <li key={b.bulletId} className="flex items-start gap-3 px-3 py-2.5 text-sm">
                <span className="mt-0.5 w-10 shrink-0 text-right font-semibold text-accent-strong figure">
                  {Math.round(b.similarity * 100)}%
                </span>
                <span className="text-ink-2">{b.text}</span>
              </li>
            ))}
          </ul>
        </div>
      )}

      {(matched.length > 0 || missing.length > 0) && (
        <dl className="grid gap-3 text-sm sm:grid-cols-2">
          {matched.length > 0 && (
            <div>
              <dt className="font-medium text-ink">{t.matched}</dt>
              <dd className="text-ink-2">{matched.join(', ')}</dd>
            </div>
          )}
          {missing.length > 0 && (
            <div>
              <dt className="font-medium text-ink">{t.missing}</dt>
              <dd className="text-ink-2">{missing.join(', ')}</dd>
            </div>
          )}
        </dl>
      )}
    </section>
  );
}

const signalLabels: Record<string, string> = t.signals;

/** "llm:mock" becomes "AI rerank": a signal is named the way its bar is, never by its internal key. */
function signalNames(degraded: string[]): string {
  const keys = new Set(degraded.map((d) => d.split(':', 1).join('')));
  return [...keys].map((k) => signalLabels[k] ?? k).join(', ');
}
