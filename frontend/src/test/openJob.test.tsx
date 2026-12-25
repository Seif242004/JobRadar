import { fireEvent, screen, waitFor } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { ingestionApi } from '@/api/ingestion';
import { matchingApi } from '@/api/matching';
import { renderRoute, signInDemo } from './render';

it('passes over cards while scrolling without asking for each job', async () => {
  signInDemo();
  const posting = vi.spyOn(ingestionApi, 'posting');
  renderRoute('/matches?band=ALL');
  const cards = await screen.findAllByRole('heading', { level: 3 });
  for (const card of cards) {
    fireEvent.touchStart(card);
    fireEvent.pointerEnter(card, { pointerType: 'mouse' });
    fireEvent.pointerLeave(card, { pointerType: 'mouse' });
  }
  await new Promise((done) => setTimeout(done, 250));
  expect(posting).not.toHaveBeenCalled();
});

it('opens a job with what its card already said', async () => {
  signInDemo();
  const { items } = await matchingApi.list({}, null);
  const { router, container } = renderRoute('/matches?band=ALL');
  await screen.findAllByRole('heading', { level: 3 });
  vi.spyOn(ingestionApi, 'posting').mockReturnValue(new Promise(() => undefined));
  const link = container.querySelector<HTMLAnchorElement>('h3 a[href*="/postings/"]');
  const title = link?.textContent ?? '';
  expect(items.some((m) => m.title === title)).toBe(true);
  await router.navigate(link?.getAttribute('href') ?? '/');
  await waitFor(() => {
    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent(title);
  });
});
