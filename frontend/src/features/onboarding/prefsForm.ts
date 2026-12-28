import type { CvPreferences, Preferences, PreferencesInput } from '@/api/profile';
import { splitList } from '@/lib/useDraft';
import { chosenFields } from './careerFields';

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
  aiConsent: _asked,
  ...rest
}: PreferencesFormValue): PreferencesInput => ({
  ...rest,
  roles: splitList(rolesText),
  cities: splitList(citiesText),
});

/** Puts the CV's suggestions into the form. Only what the CV can speak to changes. */
export function applyCvPreferences(value: PreferencesFormValue, s: CvPreferences): PreferencesFormValue {
  return {
    ...value,
    rolesText: s.roles.length ? s.roles.join(', ') : value.rolesText,
    levels: s.levels.length ? s.levels : value.levels,
    jobTypes: s.jobTypes.length ? s.jobTypes : value.jobTypes,
    fields: value.fields && s.fields.length ? s.fields : value.fields,
  };
}

const sameSet = (a: readonly string[], b: readonly string[]) =>
  a.length === b.length && a.every((x) => b.includes(x));

/** True when the form already holds everything the CV suggests, so there is nothing to offer. */
export function matchesCv(value: PreferencesFormValue, s: CvPreferences): boolean {
  const applied = applyCvPreferences(value, s);
  return (
    sameSet(splitList(applied.rolesText), splitList(value.rolesText)) &&
    sameSet(applied.levels, value.levels) &&
    sameSet(applied.jobTypes, value.jobTypes) &&
    sameSet(chosenFields(applied.fields), chosenFields(value.fields))
  );
}
