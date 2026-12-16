import type { Preferences } from '@/api/profile';
import { splitList } from '@/lib/useDraft';

/** Preferences as edited in a form: list fields are free text until saved. */
export type PreferencesFormValue = Preferences & { rolesText: string; citiesText: string };

export const prefsToForm = (p: Preferences): PreferencesFormValue => ({
  ...p,
  rolesText: p.roles.join(', '),
  citiesText: p.cities.join(', '),
});
export const formToPrefs = ({ rolesText, citiesText, ...rest }: PreferencesFormValue): Preferences => ({
  ...rest,
  roles: splitList(rolesText),
  cities: splitList(citiesText),
});
