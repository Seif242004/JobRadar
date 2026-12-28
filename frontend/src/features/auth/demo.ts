import { careerFieldSchema, type CareerField } from '@/api/common';

/** The seeded account the GitHub Pages demo signs in with (mock mode only). */
export const DEMO_ACCOUNT = { email: 'demo@example.com', password: 'radar-demo-2027' };
export const MOCK_MODE = import.meta.env.VITE_API_MOCK === 'true';
/**
 * Where the real site sends visitors who want to look around: a separate mock-mode build with sample
 * data that never calls the API, so trying it costs nothing. Empty when there is no demo site.
 */
export const DEMO_URL = MOCK_MODE ? '' : (import.meta.env.VITE_DEMO_URL ?? '');

export const DEMO_FIELD_KEY = 'jobradar.demoField';

/** Whose demo this browser has open. */
export const demoField = (): CareerField =>
  careerFieldSchema.safeParse(localStorage.getItem(DEMO_FIELD_KEY)).data ?? 'TECH';

/** Opens the demo where a visitor adds their own CV and sees its score. */
export const CHECK_CV_URL = `${MOCK_MODE ? import.meta.env.BASE_URL : DEMO_URL}?to=cv`;

/** Opens the demo as someone in this field, already signed in (mocks/chosenField.ts). */
export const demoAs = (field: CareerField) =>
  `${MOCK_MODE ? import.meta.env.BASE_URL : DEMO_URL}?as=${field.toLowerCase()}`;
