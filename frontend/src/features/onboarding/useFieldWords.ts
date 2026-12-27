import { useProfile } from '@/features/matches/useProfile';
import { fieldWords } from '@/i18n/fieldWords';
import { chosenFields } from './careerFields';

/** The hints for the first field this person chose. */
export function useFieldWords() {
  const profile = useProfile();
  return fieldWords[chosenFields(profile.data?.preferences.fields)[0] ?? 'TECH'];
}
