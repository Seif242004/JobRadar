import { useKeys } from '@/features/help/shortcuts';

const cards = () => [...document.querySelectorAll<HTMLElement>('[data-job-list] [data-job]')];
const link = (card: HTMLElement | undefined) => card?.querySelector<HTMLElement>('h3 a');
const at = (all: HTMLElement[]) => all.findIndex((c) => c.contains(document.activeElement));

function go(to: HTMLElement | undefined) {
  const next = link(to);
  if (!next) return;
  next.focus({ preventScroll: true });
  to?.scrollIntoView({ block: 'center' });
}

/** The card's own button does the work, so the key and the tap can never behave differently. */
const press = (card: HTMLElement | undefined, which: 'save' | 'hide') =>
  card?.querySelector<HTMLButtonElement>(`[data-act="${which}"]`)?.click();

/** Reads a list of jobs from the keyboard: j and k move, s saves, x hides, Enter opens, / searches. */
export function useListKeys() {
  useKeys({
    j: () => {
      const all = cards();
      go(all[Math.min(all.length - 1, at(all) + 1)]);
    },
    k: () => {
      const all = cards();
      go(all[Math.max(0, at(all) - 1)]);
    },
    s: () => {
      const all = cards();
      press(all[at(all)], 'save');
    },
    x: () => {
      const all = cards();
      const i = at(all);
      if (i < 0) return;
      const card = all[i];
      // The card goes; the next one takes over, so a run of x clears a list.
      go(all[i + 1] ?? all[i - 1]);
      press(card, 'hide');
    },
    '/': () => {
      document.querySelector<HTMLInputElement>('main input[type="search"]')?.focus();
    },
  });
}
