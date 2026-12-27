import { screen, waitFor, within } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { session } from '@/lib/http/session';
import { renderRoute, signInDemo } from './render';

it('opens a job at the top of its page and leaves the list where it was on a filter change', async () => {
  signInDemo();
  const scrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => undefined);
  const { router, container } = renderRoute('/matches?band=ALL');
  await screen.findAllByRole('heading', { level: 3 });
  scrollTo.mockClear();
  await router.navigate('/matches?band=TOP', { replace: true, preventScrollReset: true });
  expect(scrollTo).not.toHaveBeenCalled();
  const href = container.querySelector('h3 a[href*="/postings/"]')?.getAttribute('href') ?? '/';
  await router.navigate(href);
  await waitFor(() => {
    expect(scrollTo).toHaveBeenCalledWith(0, 0);
  });
});

it('marks a job as opened in the list, and forgets it on sign-out', async () => {
  signInDemo();
  const { router, container } = renderRoute('/matches?band=ALL');
  await screen.findAllByRole('heading', { level: 3 });
  expect(screen.queryByText('Opened')).not.toBeInTheDocument();
  await router.navigate(container.querySelector('h3 a[href*="/postings/"]')?.getAttribute('href') ?? '/');
  await waitFor(() => {
    expect(localStorage.getItem('jobradar.opened')).not.toBeNull();
  });
  await router.navigate('/matches?band=ALL');
  expect(await screen.findByText('Opened')).toBeInTheDocument();
  session.clear();
  expect(localStorage.getItem('jobradar.opened')).toBeNull();
});

it('stacks the tracker’s stages on a phone, without empty ones or drag handles', async () => {
  signInDemo();
  renderRoute('/applications?tab=tracker');
  const sent = await screen.findByTestId('column-SENT');
  expect(within(sent).getAllByRole('combobox').length).toBeGreaterThan(0);
  expect(screen.queryByRole('button', { name: /to another column/ })).not.toBeInTheDocument();
  for (const stage of screen.getAllByTestId(/^column-/))
    expect(within(stage).getAllByRole('listitem').length).toBeGreaterThan(0);
});
