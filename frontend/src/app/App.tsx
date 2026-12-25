import { QueryClientProvider } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { RouterProvider } from 'react-router';
import { ToastProvider } from '@/components/ui/Toast';
import { setSessionExpiredHandler } from '@/lib/http/client';
import { session } from '@/lib/http/session';
import { keepLastSeen, restoreLastSeen } from '@/lib/lastSeen';
import { createQueryClient } from './queryClient';
import { createAppRouter, preloadScreens } from './router';
import { WakeBanner } from './WakeBanner';

export function App() {
  const [queryClient] = useState(() => {
    const client = createQueryClient();
    // Before the router exists: its first loader looks for the profile right away.
    restoreLastSeen(client);
    return client;
  });
  const [router] = useState(() => createAppRouter(queryClient));

  useEffect(() => keepLastSeen(queryClient), [queryClient]);

  useEffect(() => {
    if (session.refreshToken) preloadScreens();
  }, []);

  useEffect(() => {
    setSessionExpiredHandler(() => {
      queryClient.clear();
      void router.navigate('/sign-in?expired=1');
    });
    return () => {
      setSessionExpiredHandler(null);
    };
  }, [queryClient, router]);

  return (
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <WakeBanner />
        <RouterProvider router={router} />
      </ToastProvider>
    </QueryClientProvider>
  );
}
