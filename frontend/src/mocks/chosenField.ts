import { careerFieldSchema, type CareerField } from '@/api/common';
import { DEMO_FIELD_KEY as KEY, demoField } from '@/features/auth/demo';

/** What belongs to the visitor and not to the person the demo shows. */
const KEEP = [KEY, 'jobradar.theme', 'jobradar.tour.v1', 'jobradar.splash'];

const asked = () =>
  careerFieldSchema.safeParse(new URLSearchParams(window.location.search).get('as')?.toUpperCase()).data;

/** Whose JobRadar the demo shows: a link can name the field (`?as=finance`), and the browser remembers it. */
export function chosenField(): CareerField {
  return asked() ?? demoField();
}

/**
 * Keeps the field a link asked for and takes it off the address. The CV, filters and lists on this device
 * belong to the person seen before, so they go when it is another one. True when the link named a field.
 */
export function settleField(): boolean {
  const params = new URLSearchParams(window.location.search);
  // "Check your CV" on the front page: straight to adding one, as whoever the demo showed last.
  const toCv = params.get('to') === 'cv';
  const before = demoField();
  const field = asked() ?? (toCv ? before : undefined);
  if (!field) return false;
  if (field !== before) {
    const kept = KEEP.map((key) => [key, localStorage.getItem(key)] as const);
    localStorage.clear();
    sessionStorage.clear();
    for (const [key, value] of kept) if (value !== null) localStorage.setItem(key, value);
  }
  localStorage.setItem(KEY, field);
  const url = new URL(window.location.href);
  url.searchParams.delete('as');
  if (toCv) {
    url.pathname = `${import.meta.env.BASE_URL}cv`;
    url.search = '?add=1';
  }
  window.history.replaceState(null, '', url);
  return true;
}
