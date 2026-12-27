import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';
import { db } from '@/mocks/db';
import { server } from '@/mocks/server';
import { renderRoute, signInDemo } from './render';

const jobLinks = () =>
  [...document.querySelectorAll('a[href*="/postings/"]')].map((a) => a.getAttribute('href') ?? '');
const all = () => Number(/All (\d+)/.exec(screen.getByRole('button', { name: /^All \d+/ }).textContent)?.[1]);

/** The radar's picked job, which is its best one, and how many jobs the radar counts. */
async function best() {
  await screen.findByRole('button', { name: /^All \d+/ }, { timeout: 5000 });
  await waitFor(() => {
    expect(jobLinks().length).toBeGreaterThan(0);
  });
  return { id: (jobLinks()[0] ?? '').split('/').pop() ?? '', count: all() };
}

async function cardOf(id: string) {
  const panel = await screen.findByRole('tabpanel');
  await waitFor(() => {
    expect(panel.querySelector(`a[href$="${id}"]`)).not.toBeNull();
  });
  return panel.querySelector(`a[href$="${id}"]`)?.closest('li') as HTMLElement;
}

async function hideInMatches(user: ReturnType<typeof userEvent.setup>, id: string) {
  const card = await cardOf(id);
  await user.click(within(card).getByRole('button', { name: /^Hide / }));
}

describe('a job hidden in Matches', () => {
  beforeEach(() => {
    signInDemo();
    db.feedback.clear();
  });

  it('is off the radar and its count at once, even while the server has not answered', async () => {
    const user = userEvent.setup();
    const { router } = renderRoute('/');
    const { id, count } = await best();
    await router.navigate('/matches?band=ALL');
    await cardOf(id);
    // From here on the server never answers, as when Render is asleep.
    server.use(http.all('*/matches*', () => new Promise<never>(() => undefined)));
    server.use(http.all('*/matches/*', () => new Promise<never>(() => undefined)));
    await hideInMatches(user, id);
    await router.navigate('/');
    await screen.findByRole('button', { name: /^All \d+/ }, { timeout: 5000 });
    expect(all()).toBe(count - 1);
    expect(jobLinks().some((href) => href.endsWith(id))).toBe(false);
  });

  it('comes back to the radar with Undo, and the server hears of both', async () => {
    const user = userEvent.setup();
    const { router } = renderRoute('/');
    const { id, count } = await best();
    await router.navigate('/matches?band=ALL');
    await hideInMatches(user, id);
    await waitFor(() => {
      expect(db.feedback.get(id)).toBe('HIDDEN');
    });
    await router.navigate('/');
    await user.click(await screen.findByRole('button', { name: 'Undo' }));
    await waitFor(() => {
      expect(all()).toBe(count);
    });
    expect(jobLinks().some((href) => href.endsWith(id))).toBe(true);
    await waitFor(() => {
      expect(db.feedback.has(id)).toBe(false);
    });
  });

  it('leaves the radar when skipped from its own page, and stays under All', async () => {
    const user = userEvent.setup();
    const { router } = renderRoute('/');
    const { id, count } = await best();
    await router.navigate(`/postings/${id}`);
    await user.click(await screen.findByRole('button', { name: 'More' }));
    await user.click(await screen.findByRole('button', { name: 'Skip' }));
    await router.navigate('/');
    await screen.findByRole('button', { name: /^All \d+/ }, { timeout: 5000 });
    expect(all()).toBe(count - 1);
    expect(jobLinks().some((href) => href.endsWith(id))).toBe(false);
  });

  it('can be hidden after the CV page has loaded its own list of matches', async () => {
    const user = userEvent.setup();
    const { router } = renderRoute('/cv?tab=tailor');
    await waitFor(() => {
      expect(screen.getAllByRole('button', { name: /Tailor/ }).length).toBeGreaterThan(0);
    });
    await router.navigate('/');
    const { id } = await best();
    await router.navigate('/matches?band=ALL');
    await hideInMatches(user, id);
    await waitFor(() => {
      expect(jobLinks().some((href) => href.endsWith(id))).toBe(false);
    });
    expect(db.feedback.get(id)).toBe('HIDDEN');
  });
});
