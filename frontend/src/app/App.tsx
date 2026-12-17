import { QueryClientProvider } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { RouterProvider } from 'react-router';
import { ToastProvider } from '@/components/ui/Toast';
import { setSessionExpiredHandler } from '@/lib/http/client';
import { createQueryClient } from './queryClient';
import { createAppRouter } from './router';
import { WakeBanner } from './WakeBanner';

export function App() {
  const [queryClient] = useState(createQueryClient);
  const [router] = useState(() => createAppRouter(queryClient));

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
