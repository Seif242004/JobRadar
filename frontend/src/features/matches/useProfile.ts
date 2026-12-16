import { useQuery } from '@tanstack/react-query';
import { profileApi } from '@/api/profile';
import { qk } from '@/api/queryKeys';

export const useProfile = () =>
  useQuery({ queryKey: qk.profile, queryFn: ({ signal }) => profileApi.get(signal) });
