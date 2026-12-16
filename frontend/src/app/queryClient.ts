import { MutationCache, QueryClient } from '@tanstack/react-query';
import { ApiError, SessionExpiredError } from '@/lib/http/errors';

export function createQueryClient() {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 30_000,
        gcTime: 5 * 60_000,
        refetchOnWindowFocus: true,
        // Do not hammer the gateway on client errors; one retry for flaky networks / 5xx.
        retry: (count, error) => {
          if (error instanceof SessionExpiredError) return false;
          if (error instanceof ApiError && error.status < 500) return false;
          return count < 1;
        },
      },
      mutations: { retry: false },
    },
    mutationCache: new MutationCache(),
  });
}
