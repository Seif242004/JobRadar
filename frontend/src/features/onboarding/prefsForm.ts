import type { Preferences, PreferencesInput } from '@/api/profile';
import { splitList } from '@/lib/useDraft';

/** Preferences as edited in a form: list fields are free text until saved. */
export type PreferencesFormValue = Preferences & { rolesText: string; citiesText: string };

export const prefsToForm = (p: Preferences): PreferencesFormValue => ({
  ...p,
  rolesText: p.roles.join(', '),
  citiesText: p.cities.join(', '),
});
export const formToPrefs = ({
  rolesText,
  citiesText,
  onboardingCompletedAt: _done,
  ...rest
}: PreferencesFormValue): PreferencesInput => ({
  ...rest,
  roles: splitList(rolesText),
  cities: splitList(citiesText),
});
