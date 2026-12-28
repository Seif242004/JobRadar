import { render, screen, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { RouterProvider } from 'react-router';
import { QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { resetOpening } from '@/api/opening';
import { createQueryClient } from '@/app/queryClient';
import { createTestRouter } from '@/app/router';
import { ToastProvider } from '@/components/ui/Toast';
import { restoreLastSeen, saveLastSeen } from '@/lib/lastSeen';
import { session } from '@/lib/http/session';
import { db, DEMO_USER_ID, issueTokens } from '@/mocks/db';
import { server } from '@/mocks/server';
import { signInDemo } from './render';

const asked: string[] = [];

/** Opens the app as a fresh page load would, with whatever the last visit left on the device. */
function openApp() {
  asked.length = 0;
  resetOpening();
  const client = createQueryClient();
  restoreLastSeen(client);
  const router = createTestRouter(client, ['/']);
  const view = render(
    <QueryClientProvider client={client}>
      <ToastProvider>
        <RouterProvider router={router} />
      </ToastProvider>
    </QueryClientProvider>,
  );
  return { client, view };
}

const radarShown = async () => {
  await screen.findByRole('button', { name: /^All \d+/ });
  await waitFor(() => {
    expect(screen.getAllByRole('link', { name: /Top matches/ })[0]).toHaveTextContent(/\d/);
  });
};
const reads = () => asked.filter((path) => !path.includes('/stream') && !path.includes('/auth/'));

describe('opening the app', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    signInDemo();
    db.feedback.clear();
    localStorage.removeItem('jobradar.lastSeen');
    server.events.on('request:start', ({ request }) => {
      const url = new URL(request.url);
      asked.push(url.pathname + url.search);
    });
  });
  afterEach(() => {
    server.events.removeAllListeners();
    vi.useRealTimers();
    resetOpening();
  });

  it('asks for what the radar needs in one request, and only for the change the next time', async () => {
    const first = openApp();
    await radarShown();
    // The first visit reads the profile to know where to go, and who this is; the rest comes together.
    const one = reads();
    expect(one.filter((path) => path.includes('/opening'))).toHaveLength(1);
    expect(one.some((path) => /\/(matches|sources|notifications)(\?|\/stats|$)/.test(path))).toBe(false);
    saveLastSeen(first.client);
    first.view.unmount();

    vi.setSystemTime(Date.now() + 40 * 60_000);
    openApp();
    await radarShown();
    await waitFor(() => {
      expect(reads()).toHaveLength(1);
    });
    expect(reads()[0]).toMatch(
      /\/opening\?parts=profile%2Csources%2Cnotifications%2Cmatches&days=\d+&seen=t\d+/,
    );
  });

  it('asks for nothing twice: a visit a minute later only checks the notifications', async () => {
    const first = openApp();
    await radarShown();
    saveLastSeen(first.client);
    first.view.unmount();

    vi.setSystemTime(Date.now() + 60_000);
    openApp();
    await radarShown();
    await waitFor(() => {
      expect(reads().map((path) => path.replace(/^.*\/notifications.*/, 'notifications'))).toEqual([
        'notifications',
      ]);
    });
  });

  /** Only the refresh token outlives a closed tab. */
  const closeTab = () => {
    const refreshToken = session.refreshToken;
    session.clear();
    localStorage.setItem('jobradar.refreshToken', refreshToken ?? '');
  };

  it('comes back with one request for the session and the radar together', async () => {
    closeTab();
    const { client, view } = openApp();
    await radarShown();
    expect(asked.filter((path) => !path.includes('/stream'))).toEqual([
      expect.stringMatching(/\/auth\/refresh\?parts=me%2Cprofile%2Csources%2Cnotifications%2Cmatches$/),
    ]);
    saveLastSeen(client);
    view.unmount();

    closeTab();
    vi.setSystemTime(Date.now() + 40 * 60_000);
    openApp();
    await radarShown();
    await waitFor(() => {
      expect(asked.filter((path) => !path.includes('/stream'))).toEqual([
        expect.stringMatching(/\/auth\/refresh\?parts=.*&days=\d+&seen=t\d+$/),
      ]);
    });
  });

  it('asks separately when the server only renews the session', async () => {
    server.use(http.post('*/auth/refresh', () => HttpResponse.json(issueTokens(DEMO_USER_ID))));
    closeTab();
    openApp();
    await radarShown();
    expect(asked.filter((path) => path.includes('/auth/refresh'))).toHaveLength(1);
    expect(reads().filter((path) => path.includes('/opening'))).toHaveLength(1);
  });

  it('works with a server that has no such address', async () => {
    server.use(http.get('*/opening', () => new HttpResponse(null, { status: 404 })));
    openApp();
    await radarShown();
    const paths = reads().map((path) => path.replace(/^.*\/api/, '').replace(/\?.*/, ''));
    expect(paths).toEqual(
      expect.arrayContaining(['/matches', '/matches/stats', '/sources', '/notifications']),
    );
  });
});
