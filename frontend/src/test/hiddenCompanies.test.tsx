import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { expect, it } from 'vitest';
import { hiddenCompanies, withCompany, withoutCompany } from '@/features/matches/hiddenCompanies';
import { db, DEMO_USER_ID, profileFor } from '@/mocks/db';
import { renderRoute, signInDemo } from './render';

it('keeps companies apart from excluded words, whatever the case', () => {
  const words = withCompany(['senior', 'company:Acme'], ' ACME ');
  expect(words).toEqual(['senior', 'company:ACME']);
  expect(hiddenCompanies(words)).toEqual(['ACME']);
  expect(withoutCompany(words, 'acme')).toEqual(['senior']);
});

it('hides every job of a company from its job page, and Undo brings them back', async () => {
  signInDemo();
  const user = userEvent.setup();
  const { router, container } = renderRoute('/matches?band=ALL');
  await screen.findAllByRole('heading', { level: 3 });
  const href = container.querySelector('h3 a[href*="/postings/"]')?.getAttribute('href') ?? '/';
  await router.navigate(href);
  await user.click(await screen.findByRole('button', { name: 'More' }));
  await user.click(await screen.findByRole('button', { name: /^Hide all jobs from / }));
  await waitFor(() => {
    expect(hiddenCompanies(profileFor(DEMO_USER_ID).preferences.excludeKeywords)).toHaveLength(1);
  });
  expect(router.state.location.pathname).toBe('/matches');
  await user.click(await screen.findByRole('button', { name: 'Undo' }));
  await waitFor(() => {
    expect(hiddenCompanies(profileFor(DEMO_USER_ID).preferences.excludeKeywords)).toHaveLength(0);
  });
});

it('hides every job that names a language in its title, from the page of one', async () => {
  signInDemo();
  const user = userEvent.setup();
  const { router, container } = renderRoute('/matches?band=ALL');
  await screen.findAllByRole('heading', { level: 3 });
  const href = container.querySelector('h3 a[href*="/postings/"]')?.getAttribute('href') ?? '/';
  const posting = db.postings.find((p) => href.includes(p.id));
  if (!posting) throw new Error('no posting');
  const before = posting.title;
  posting.title = 'Accountant (German speaker)';
  try {
    await router.navigate(href);
    await user.click(await screen.findByRole('button', { name: 'More' }));
    await user.click(await screen.findByRole('button', { name: /^Hide all jobs with “German”/ }));
    const words = () => profileFor(DEMO_USER_ID).preferences.excludeKeywords;
    await waitFor(() => expect(words()).toContain('german'));
    await user.click(await screen.findByRole('button', { name: 'Undo' }));
    await waitFor(() => expect(words()).not.toContain('german'));
  } finally {
    posting.title = before;
  }
});
