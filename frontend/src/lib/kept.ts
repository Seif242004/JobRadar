/** Older than this, a list from an earlier visit says so. */
export const KEPT_AFTER_MS = 60 * 60_000;

export interface KeptQuery {
  dataUpdatedAt: number;
  isError: boolean;
  isFetching: boolean;
  refetch: () => Promise<unknown>;
}

/** How a list on screen stands: current, an old one being replaced, or one the server did not answer for. */
export function keptState(query: KeptQuery, now = Date.now()): 'current' | 'asking' | 'failed' {
  if (query.isError && !query.isFetching) return 'failed';
  return query.isFetching && query.dataUpdatedAt > 0 && now - query.dataUpdatedAt > KEPT_AFTER_MS
    ? 'asking'
    : 'current';
}
