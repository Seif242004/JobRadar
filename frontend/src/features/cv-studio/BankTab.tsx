import { useQuery } from '@tanstack/react-query';
import type { Profile } from '@/api/profile';
import { profileApi } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { cv as cvText } from '@/i18n/cv';
import { BaseCvsTab } from './BaseCvsTab';
import { BulletsTab } from './BulletsTab';
import { SuggestionCard } from './SuggestionCard';

const t = cvText;

/**
 * Everything about the bullets in one list: rewrites waiting for a decision first (only when there
 * are some), then the bank itself, then the named selections tailoring starts from.
 */
export function BankTab({ profile }: { profile: Profile }) {
  const suggestions = useQuery({
    queryKey: qk.suggestions,
    queryFn: ({ signal }) => profileApi.suggestions(signal),
  });
  const waiting = suggestions.data ?? [];
  return (
    <div className="flex flex-col gap-10">
      {waiting.length > 0 && (
        <section aria-labelledby="cv-suggestions-title" className="flex flex-col gap-3">
          <h2 id="cv-suggestions-title" className="text-xl font-semibold">
            {t.tabs.suggestions} ({waiting.length})
          </h2>
          <p className="text-ink-2">{t.suggestionsLede}</p>
          <ul className="flex flex-col gap-4">
            {waiting.map((s) => (
              <li key={s.id}>
                <SuggestionCard suggestion={s} />
              </li>
            ))}
          </ul>
        </section>
      )}
      <BulletsTab profile={profile} />
      <section aria-labelledby="cv-base-title" className="flex flex-col gap-3 border-t border-line pt-6">
        <h2 id="cv-base-title" className="text-xl font-semibold">
          {t.tabs.baseCvs}
        </h2>
        <BaseCvsTab profile={profile} />
      </section>
    </div>
  );
}
