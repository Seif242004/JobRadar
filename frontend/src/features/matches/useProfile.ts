import { useQuery } from '@tanstack/react-query';
import { profileApi } from '@/api/profile';
import { qk } from '@/api/queryKeys';

export const useProfile = () =>
  useQuery({
    queryKey: qk.profile,
    queryFn: ({ signal }) => profileApi.get(signal),
    // Only the person changes it, and every change here updates or refreshes it.
    staleTime: 15 * 60_000,
  });
