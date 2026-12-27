import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { FILTER_KEYS } from '@/features/matches/filters';
import { filterQuery } from '@/features/matches/savedFilters';
import { watchInstall } from '@/lib/install';
import { db } from '@/mocks/db';
import { server } from '@/mocks/server';
import { previewPlugin } from '../../preview';
import { renderRoute, signInDemo } from './render';

describe('kept searches', () => {
  beforeEach(() => {
    signInDemo();
    localStorage.removeItem('jobradar.filters.v1');
  });

  it('keeps a search as a chip, brings it back in one tap and forgets it again', async () => {
    const user = userEvent.setup();
    const { router } = renderRoute('/matches?band=ALL&kind=INTERNSHIP&days=30');
    await user.click(await screen.findByRole('button', { name: 'Keep this search' }));
    await user.click(screen.getByRole('button', { name: 'Clear filters' }));
    await waitFor(() => {
      expect(router.state.location.search).not.toContain('kind');
    });
    const chip = await screen.findByRole('button', { name: /^Internship · / });
    expect(chip).toHaveAttribute('aria-pressed', 'false');
    await user.click(chip);
    await waitFor(() => {
      expect(router.state.location.search).toContain('kind=INTERNSHIP');
    });
    expect(router.state.location.search).toContain('days=30');
    await user.click(screen.getByRole('button', { name: 'Forget this search' }));
    await waitFor(() => {
      expect(localStorage.getItem('jobradar.filters.v1')).toBeNull();
    });
  });

  it('knows the same search in any order and leaves the tab out', () => {
    expect(filterQuery(new URLSearchParams('days=7&band=TOP&kind=INTERNSHIP'), FILTER_KEYS)).toBe(
      filterQuery(new URLSearchParams('kind=INTERNSHIP&days=7'), FILTER_KEYS),
    );
  });

  it('remembers the order for the next visit', async () => {
    const user = userEvent.setup();
    const first = renderRoute('/matches?band=ALL');
    await user.selectOptions(await screen.findByRole('combobox', { name: 'Sort by' }), 'Newest');
    first.unmount();
    renderRoute('/matches?band=ALL');
    expect(await screen.findByRole('combobox', { name: 'Sort by' })).toHaveValue('NEWEST');
    localStorage.removeItem('jobradar.sort');
  });
});

describe('the app on a phone', () => {
  afterEach(() => {
    Reflect.deleteProperty(navigator, 'setAppBadge');
  });

  it('is installed from Settings when the browser offers it', async () => {
    const user = userEvent.setup();
    signInDemo();
    watchInstall();
    renderRoute('/settings');
    await screen.findByRole('heading', { name: 'Appearance' });
    expect(screen.queryByRole('button', { name: 'Install JobRadar' })).toBeNull();
    const prompt = vi.fn(() => Promise.resolve());
    act(() => {
      window.dispatchEvent(
        Object.assign(new Event('beforeinstallprompt', { cancelable: true }), {
          prompt,
          userChoice: Promise.resolve({ outcome: 'accepted' }),
        }),
      );
    });
    await user.click(await screen.findByRole('button', { name: 'Install JobRadar' }));
    expect(prompt).toHaveBeenCalledOnce();
    await waitFor(() => {
      expect(screen.queryByRole('button', { name: 'Install JobRadar' })).toBeNull();
    });
  });

  it('shows the unread count on its icon', async () => {
    const setAppBadge = vi.fn(() => Promise.resolve());
    Object.assign(navigator, { setAppBadge });
    signInDemo();
    renderRoute('/notifications');
    const unread = db.notifications.filter((n) => !n.readAt).length;
    await waitFor(() => {
      expect(setAppBadge).toHaveBeenCalledWith(unread);
    });
  });
});

describe('Copilot, notifications and a job that is gone', () => {
  beforeEach(() => {
    signInDemo();
  });

  it('suggests questions about the job it was opened from', async () => {
    renderRoute(`/copilot?postingId=${db.postings[0]?.id ?? ''}`);
    const prompts = await screen.findByRole('list', { name: 'Suggested prompts' });
    expect(within(prompts).getByRole('button', { name: /interview for this job/ })).toBeInTheDocument();
    expect(within(prompts).queryByText(/top match/)).toBeNull();
  });

  it('narrows notifications to the unread ones', async () => {
    const user = userEvent.setup();
    renderRoute('/notifications');
    const read = db.notifications.find((n) => n.readAt)?.title ?? '';
    const main = await screen.findByRole('main');
    expect(await within(main).findByText(read)).toBeInTheDocument();
    await user.click(screen.getByRole('checkbox', { name: 'Unread only' }));
    expect(within(main).queryByText(read)).toBeNull();
  });

  it('names a job that is gone and offers the tracker', async () => {
    renderRoute('/postings/nothing-here');
    expect(await screen.findByRole('heading', { level: 1, name: 'Job not found' })).toBeInTheDocument();
    expect(document.title).toContain('Job not found');
    expect(screen.getByRole('link', { name: 'Open my tracker' })).toBeInTheDocument();
  });

  it('takes the real day of an application written down later', async () => {
    const user = userEvent.setup();
    const app = db.applications.find((a) => a.status === 'APPLIED_MANUALLY');
    if (!app) throw new Error('the demo has no application sent by hand');
    let sent = '';
    server.use(
      http.put('*/api/applications/:id/applied-on', async ({ request }) => {
        sent = ((await request.json()) as { on: string }).on;
        return HttpResponse.json({ ...app, sentAt: `${sent}T12:00:00Z` });
      }),
    );
    renderRoute(`/postings/${app.postingId}`);
    await user.click(await screen.findByText('Applied on another day?'));
    const day = new Date(Date.now() - 20 * 86_400_000).toISOString().slice(0, 10);
    const box = screen.getByLabelText('Day you applied');
    await user.clear(box);
    await user.type(box, day);
    await user.click(screen.getByRole('button', { name: 'Change the day' }));
    expect(await screen.findByText(/^Applied on .* Your reminder moves with it\.$/)).toBeInTheDocument();
    expect(sent).toBe(day);
  });
});

describe('a shared link', () => {
  const tags = (site?: string) => {
    const plugin = previewPlugin(site) as unknown as {
      transformIndexHtml: () => { attrs: Record<string, string> }[];
    };
    return new Map(
      plugin.transformIndexHtml().map((t) => [t.attrs.property ?? t.attrs.name, t.attrs.content]),
    );
  };
  it('shows a picture by its full address, and none without one', () => {
    expect(tags('https://example.github.io/JobRadar').get('og:image')).toBe(
      'https://example.github.io/JobRadar/preview.png',
    );
    expect(tags().get('og:image')).toBeUndefined();
    expect(tags().get('og:title')).toContain('JobRadar');
  });
});
