import { useQueryClient } from '@tanstack/react-query';
import { useCallback } from 'react';
import type { MatchSummary } from '@/api/matching';
import { profileApi, type Profile } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';
import { refreshSoon, takeOut } from './matchCache';

/** How a company is written among the excluded words; matching turns down all of its jobs. */
const PREFIX = 'company:';

const isCompany = (word: string) => word.toLowerCase().startsWith(PREFIX);
const keyOf = (name: string) => name.toLowerCase().trim().replace(/\s+/g, ' ');
const nameOf = (word: string) => word.slice(PREFIX.length).trim();

export const hiddenCompanies = (excludeKeywords: string[]) => excludeKeywords.filter(isCompany).map(nameOf);

export function withoutCompany(excludeKeywords: string[], name: string) {
  return excludeKeywords.filter((word) => !isCompany(word) || keyOf(nameOf(word)) !== keyOf(name));
}

export function withCompany(excludeKeywords: string[], name: string) {
  return [...withoutCompany(excludeKeywords, name), `${PREFIX}${name.trim()}`];
}

/** Whether a match is from one of these companies. */
export function isFrom(names: string[]) {
  const keys = new Set(names.map(keyOf));
  return (m: Pick<MatchSummary, 'companyName'>) => keys.has(keyOf(m.companyName ?? ''));
}

/**
 * Whether a match is still worth showing: not hidden, not from a hidden company, and not already dealt
 * with (skipped or applied to). `handledToo` keeps those last ones, for the All tab;
 * `hiddenOnly` is for the list of what was hidden.
 */
export function wanted(
  excludeKeywords: string[] | undefined,
  { handledToo = false, hiddenOnly = false } = {},
) {
  const fromHidden = isFrom(hiddenCompanies(excludeKeywords ?? []));
  if (hiddenOnly) return (m: MatchSummary) => m.feedback === 'HIDDEN';
  return (m: MatchSummary) =>
    m.feedback !== 'HIDDEN' &&
    (handledToo || (m.feedback !== 'SKIPPED' && m.feedback !== 'APPLIED')) &&
    !fromHidden(m);
}

/** Hides every job of a company, now and later, with an Undo in the toast. Settings lists them too. */
export function useHideCompany() {
  const queryClient = useQueryClient();
  const toast = useToast();
  return useCallback(
    async (name: string) => {
      const save = async (change: typeof withCompany) => {
        const { preferences } = await queryClient.query({
          queryKey: qk.profile,
          queryFn: ({ signal }) => profileApi.get(signal),
          staleTime: 0,
        });
        const saved = await profileApi.saveExclusions(change(preferences.excludeKeywords, name));
        queryClient.setQueryData<Profile>(qk.profile, (p) => (p ? { ...p, preferences: saved } : p));
      };
      try {
        await save(withCompany);
      } catch (error) {
        toast.show(messageOf(error), 'error');
        return;
      }
      // The lists and the radar follow at once; the server takes the matches off its own a moment later.
      const putBack = takeOut(queryClient, isFrom([name]));
      toast.show(fmt(en.posting.companyHidden, { company: name }), 'info', {
        durationMs: 7000,
        action: {
          label: en.app.undo,
          onClick: () => {
            putBack();
            save(withoutCompany)
              .then(() => {
                // The server scores the company's jobs again before it lists them.
                refreshSoon(queryClient, 4000);
              })
              .catch((error: unknown) => {
                toast.show(messageOf(error), 'error');
              });
          },
        },
      });
    },
    [queryClient, toast],
  );
}
