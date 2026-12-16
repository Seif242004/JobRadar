import { QueryClientProvider } from '@tanstack/react-query';
import { render } from '@testing-library/react';
import type { ReactElement, ReactNode } from 'react';
import { MemoryRouter, RouterProvider } from 'react-router';
import { createQueryClient } from '@/app/queryClient';
import { createTestRouter } from '@/app/router';
import { ToastProvider } from '@/components/ui/Toast';
import { session } from '@/lib/http/session';
import { DEMO_USER_ID, issueTokens } from '@/mocks/db';

export function testQueryClient() {
  const qc = createQueryClient();
  qc.setDefaultOptions({
    queries: { retry: false, staleTime: Infinity, refetchOnWindowFocus: false },
    mutations: { retry: false },
  });
  return qc;
}

/** Signs the demo user in against the mock backend. */
export function signInDemo(userId = DEMO_USER_ID) {
  session.set(issueTokens(userId));
}

/** Renders the real route tree at `path`. */
export function renderRoute(path: string) {
  const queryClient = testQueryClient();
  const router = createTestRouter(queryClient, [path]);
  const utils = render(
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <RouterProvider router={router} />
      </ToastProvider>
    </QueryClientProvider>,
  );
  return { ...utils, router, queryClient };
}

/** Renders one component with the app's providers and a memory router. */
export function renderWithProviders(ui: ReactElement, { path = '/' }: { path?: string } = {}) {
  const queryClient = testQueryClient();
  const Wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <MemoryRouter initialEntries={[path]}>{children}</MemoryRouter>
      </ToastProvider>
    </QueryClientProvider>
  );
  return { ...render(ui, { wrapper: Wrapper }), queryClient };
}
