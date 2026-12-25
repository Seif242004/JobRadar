import { QueryClientProvider } from '@tanstack/react-query';
import { render, screen } from '@testing-library/react';
import { RouterProvider } from 'react-router';
import { expect, it } from 'vitest';
import { matchingApi } from '@/api/matching';
import { profileApi } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { createQueryClient } from '@/app/queryClient';
import { createTestRouter } from '@/app/router';
import { ToastProvider } from '@/components/ui/Toast';
import { setRefreshFn } from '@/lib/http/client';
import { session } from '@/lib/http/session';
import { restoreLastSeen, saveLastSeen } from '@/lib/lastSeen';
import { DEMO_USER_ID, issueTokens } from '@/mocks/db';

it('shows the last visit’s radar while the server has not answered anything yet', async () => {
  session.set(issueTokens(DEMO_USER_ID));
  const first = createQueryClient();
  const profile = await profileApi.get();
  const maxAge = profile.preferences.maxPostingAgeDays;
  const list = await matchingApi.list({ limit: 100, postedWithinDays: maxAge }, null);
  first.setQueryData(qk.profile, profile);
  first.setQueryData([...qk.matches.radar(), maxAge], list);
  saveLastSeen(first);

  // A reload: only the refresh token is left, and the server is slow to take it.
  const refreshToken = session.refreshToken ?? '';
  session.set({ accessToken: null as unknown as string, refreshToken });
  setRefreshFn(() => new Promise(() => undefined));
  const again = createQueryClient();
  restoreLastSeen(again);
  render(
    <QueryClientProvider client={again}>
      <ToastProvider>
        <RouterProvider router={createTestRouter(again, ['/'])} />
      </ToastProvider>
    </QueryClientProvider>,
  );

  const best = [...list.items].sort((a, b) => (b.fitScore ?? 0) - (a.fitScore ?? 0))[0];
  expect((await screen.findAllByText(new RegExp(best?.title ?? 'none', 'i')))[0]).toBeInTheDocument();
});
