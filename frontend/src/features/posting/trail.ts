/**
 * Where a job was opened from: the page to go back to, with its filters, and the jobs listed there in
 * order, so "Next job" needs no trip back to the list. Kept in memory only: after a reload the job page
 * simply offers the way to Matches.
 */
const JOB = '/postings/';

let place: string | null = null;
let list: { place: string; ids: string[] } | null = null;

/** Called on every move inside the app; job pages themselves don't count as a place. */
export function rememberPlace(path: string) {
  if (!path.startsWith(JOB)) place = path;
}

/** The jobs a page lists, in the order they are read. */
export function rememberJobs(path: string, ids: string[]) {
  list = { place: path, ids: [...new Set(ids)] };
}

export const placeBefore = () => place;

/** The jobs before and after this one on the page it was opened from, or null when it was not on a list. */
export function neighbours(id: string): { prev?: string; next?: string; at: number; of: number } | null {
  if (list?.place !== place) return null;
  const i = list.ids.indexOf(id);
  if (i < 0 || list.ids.length < 2) return null;
  return { prev: list.ids[i - 1], next: list.ids[i + 1], at: i + 1, of: list.ids.length };
}
