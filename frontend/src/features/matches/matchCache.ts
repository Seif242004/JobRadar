import type { QueryClient } from '@tanstack/react-query';
import { levelOf, matchingApi, type MatchFilters, type MatchStats, type MatchSummary } from '@/api/matching';
import { forgetTag } from '@/api/opening';
import { qk } from '@/api/queryKeys';
import { knownMatch } from './knownMatch';

/** The two shapes a cached list has: one answer (the radar, the CV pickers) or pages (Matches). */
interface Listed {
  items?: MatchSummary[];
  pages?: { items: MatchSummary[] }[];
}

type Edit = (items: MatchSummary[], page: number) => MatchSummary[];

function edited(data: Listed, edit: Edit): Listed {
  if (Array.isArray(data.pages))
    return { ...data, pages: data.pages.map((p, i) => ({ ...p, items: edit(p.items, i) })) };
  return Array.isArray(data.items) ? { ...data, items: edit(data.items, 0) } : data;
}

/** Every place that shows matches: the radar, all tabs and filters of Matches, the CV pickers. */
const lists = (client: QueryClient) =>
  client
    .getQueriesData<Listed>({ queryKey: qk.matches.all })
    .filter(([, data]) => Array.isArray(data?.pages) || Array.isArray(data?.items));

/** Changes a match everywhere it is shown, without waiting for the server. */
export function editMatches(client: QueryClient, edit: (match: MatchSummary) => MatchSummary) {
  forgetTag(client);
  for (const [key] of lists(client))
    client.setQueryData<Listed>(key, (data) => data && edited(data, (items) => items.map(edit)));
}

/** @param total false for jobs that leave the bands and fit levels but stay under All */
function count(client: QueryClient, matches: MatchSummary[], by: 1 | -1, total = true) {
  client.setQueryData<MatchStats>(qk.matches.stats, (stats) => {
    if (!stats) return stats;
    const next = { ...stats, perBand: { ...stats.perBand }, perFit: stats.perFit && { ...stats.perFit } };
    for (const m of matches) {
      const level = levelOf(m);
      if (total) next.total = Math.max(0, next.total + by);
      next.perBand[m.band] = Math.max(0, (next.perBand[m.band] ?? 0) + by);
      if (next.perFit) next.perFit[level] = Math.max(0, (next.perFit[level] ?? 0) + by);
    }
    return next;
  });
}

/** Moves the counts of the Saved tab and of the hidden jobs with what the person just did. */
export function countMark(client: QueryClient, from: MatchSummary['feedback'], to: MatchSummary['feedback']) {
  client.setQueryData<MatchStats>(qk.matches.stats, (stats) => {
    if (!stats || from === to) return stats;
    const step = (kind: string) => (to === kind ? 1 : 0) - (from === kind ? 1 : 0);
    const moved = (n: number | undefined, kind: string) =>
      n === undefined ? undefined : Math.max(0, n + step(kind));
    return { ...stats, saved: moved(stats.saved, 'SAVED'), hidden: moved(stats.hidden, 'HIDDEN') };
  });
}

/**
 * Takes matches off every list, the radar and the counts at once, and returns how to put them back.
 * Only these come back, each where it was: other matches hidden in between stay hidden.
 */
export function takeOut(client: QueryClient, gone: (match: MatchSummary) => boolean): () => void {
  // An answer already on its way would bring them back.
  void client.cancelQueries({ queryKey: qk.matches.all });
  forgetTag(client);
  const taken = lists(client).map(([key, data]) => {
    const spots: { page: number; at: number; match: MatchSummary }[] = [];
    edited(data ?? {}, (items, page) => {
      items.forEach((match, at) => {
        if (gone(match)) spots.push({ page, at, match });
      });
      return items;
    });
    client.setQueryData<Listed>(key, (d) => d && edited(d, (items) => items.filter((m) => !gone(m))));
    return { key, spots };
  });
  const matches = [
    ...new Map(taken.flatMap((t) => t.spots).map((s) => [s.match.postingId, s.match])).values(),
  ];
  count(client, matches, -1);
  return () => {
    for (const { key, spots } of taken)
      client.setQueryData<Listed>(
        key,
        (d) =>
          d &&
          edited(d, (items, page) => {
            const next = [...items];
            for (const s of spots)
              if (s.page === page && !next.some((m) => m.postingId === s.match.postingId))
                next.splice(Math.min(s.at, next.length), 0, s.match);
            return next;
          }),
      );
    count(client, matches, 1);
  };
}

/**
 * After a save or a hide went through: every list already shows it, so nothing is asked again. It used to
 * ask for every page of the open list, the counts and the filters, seven requests for one hidden job with
 * five pages loaded. Only the Saved and Hidden lists can miss a job, and a job's own page can still show the old mark.
 */
export function settled(client: QueryClient, postingId: string) {
  void client.invalidateQueries({ queryKey: qk.matches.detail(postingId), refetchType: 'none' });
  void client.invalidateQueries({
    predicate: ({ queryKey: [root, kind, filters] }) => {
      const f = filters as MatchFilters | undefined;
      return root === 'matches' && kind === 'list' && (f?.saved === true || f?.hidden === true);
    },
  });
}

const handled = (m: MatchSummary) => m.feedback === 'SKIPPED' || m.feedback === 'APPLIED';

/** Puts the person's mark on a job everywhere it is listed, and keeps the counts of the tabs in step. */
export function markMatch(client: QueryClient, postingId: string, feedback: MatchSummary['feedback']) {
  const before = knownMatch(client, postingId);
  editMatches(client, (m) => (m.postingId === postingId ? { ...m, feedback } : m));
  if (!before) return;
  const after = { ...before, feedback };
  countMark(client, before.feedback, feedback);
  if (handled(before) !== handled(after)) count(client, [before], handled(after) ? -1 : 1, false);
}

/** A job that was applied to leaves the radar and the fit tabs, on every device; All keeps it, marked. */
export function markAppliedInLists(client: QueryClient, postingId: string) {
  markMatch(client, postingId, 'APPLIED');
  // The tracker has it either way, so a mark that fails to save is not worth an error.
  matchingApi
    .feedback(postingId, 'APPLIED')
    .then(() => {
      settled(client, postingId);
    })
    .catch(() => undefined);
}

const waiting = new WeakMap<QueryClient, number>();

/** Asks the server for the lists again once the person has paused: after a failure, or a change it works out. */
export function refreshSoon(client: QueryClient, afterMs = 1200) {
  window.clearTimeout(waiting.get(client));
  waiting.set(
    client,
    window.setTimeout(() => {
      void client.invalidateQueries({ queryKey: qk.matches.all });
    }, afterMs),
  );
}
