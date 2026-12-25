import type { QueryClient } from '@tanstack/react-query';
import type { MatchSummary } from '@/api/matching';
import { qk } from '@/api/queryKeys';

interface Listed {
  items?: MatchSummary[];
  pages?: { items: MatchSummary[] }[];
}

/** What a list on this device already says about a job, to show while its own page loads. */
export function knownMatch(client: QueryClient, postingId: string): MatchSummary | undefined {
  for (const [, data] of client.getQueriesData<Listed>({ queryKey: qk.matches.all })) {
    const items = data?.items ?? data?.pages?.flatMap((page) => page.items) ?? [];
    const found = items.find((m) => m.postingId === postingId);
    if (found) return found;
  }
  return undefined;
}
