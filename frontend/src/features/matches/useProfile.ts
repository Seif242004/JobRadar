import { useQuery } from '@tanstack/react-query';
import { FRESH_MS, fromOpening } from '@/api/opening';
import { profileApi, profileSchema } from '@/api/profile';
import { qk } from '@/api/queryKeys';

export const useProfile = () =>
  useQuery({
    queryKey: qk.profile,
    queryFn: ({ signal }) => fromOpening('profile', profileSchema, () => profileApi.get(signal)),
    // Only the person changes it, and every change here updates or refreshes it.
    staleTime: FRESH_MS.profile,
  });
