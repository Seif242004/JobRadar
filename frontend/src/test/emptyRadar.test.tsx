import { QueryClientProvider } from '@tanstack/react-query';
import { render, screen, waitFor } from '@testing-library/react';
import { RouterProvider } from 'react-router';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';
import { matchingApi } from '@/api/matching';
import { profileApi } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { createTestRouter } from '@/app/router';
import { ToastProvider } from '@/components/ui/Toast';
import { db } from '@/mocks/db';
import { server } from '@/mocks/server';
import { renderRoute, signInDemo, testQueryClient } from './render';

const HOUR = 60 * 60_000;

/** Opens the radar with a list kept from 18 hours ago; `jobs` says whether it had any. */
async function openWithKept(jobs: boolean) {
  const profile = await profileApi.get();
  const days = profile.preferences.maxPostingAgeDays;
  const list = await matchingApi.list({ limit: 100, postedWithinDays: days }, null);
  const client = testQueryClient();
  client.setQueryDefaults(qk.matches.all, { staleTime: 5 * 60_000 });
  const updatedAt = Date.now() - 18 * HOUR;
  client.setQueryData(qk.profile, profile);
  client.setQueryData([...qk.matches.radar(), days], jobs ? list : { ...list, items: [] }, { updatedAt });
  const show = () =>
    render(
      <QueryClientProvider client={client}>
        <ToastProvider>
          <RouterProvider router={createTestRouter(client, ['/'])} />
        </ToastProvider>
      </QueryClientProvider>,
    );
  return show;
}

const never = () => new Promise<never>(() => undefined);

describe('an empty radar', () => {
  beforeEach(() => {
    signInDemo();
    db.feedback.clear();
  });

  it('says that you hid every job that fits, and leads to them', async () => {
    const { items } = await matchingApi.list({ limit: 100 }, null);
    for (const m of items) await matchingApi.feedback(m.postingId, 'HIDDEN');
    const { router } = renderRoute('/');
    expect(await screen.findByText('You have been through every job')).toBeInTheDocument();
    expect(screen.queryByText('Nothing new right now')).not.toBeInTheDocument();
    await userEvent.setup().click(screen.getByRole('link', { name: 'See jobs you hid' }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('band=HIDDEN');
    });
  });

  it('says it is still checking while all it has is an old list', async () => {
    const show = await openWithKept(false);
    server.use(http.all('*/opening*', never), http.all('*/matches*', never));
    show();
    expect((await screen.findAllByText(/Checking for new jobs/)).length).toBeGreaterThan(0);
    expect(screen.getByText(/Your radar was empty 18 h ago/)).toBeInTheDocument();
    expect(screen.queryByText('Nothing new right now')).not.toBeInTheDocument();
  });

  it('says that nobody answered instead of that there are no jobs', async () => {
    const show = await openWithKept(false);
    const down = () => new HttpResponse(null, { status: 502 });
    server.use(http.all('*/opening*', down), http.all('*/matches*', down), http.all('*/matches/*', down));
    show();
    expect(await screen.findByText('JobRadar is not answering right now.')).toBeInTheDocument();
    expect(screen.getAllByRole('button', { name: 'Try again' }).length).toBeGreaterThan(0);
    expect(screen.queryByText('Nothing new right now')).not.toBeInTheDocument();
  });

  it('marks a full list from an earlier visit as old', async () => {
    const show = await openWithKept(true);
    server.use(http.all('*/opening*', never), http.all('*/matches*', never));
    show();
    expect(await screen.findByText(/This is your list from 18 h ago/)).toBeInTheDocument();
  });
});
