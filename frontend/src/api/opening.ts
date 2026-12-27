import type { QueryClient } from '@tanstack/react-query';
import { z } from 'zod';
import { request } from '@/lib/http/client';
import type { Profile } from './profile';
import { qk } from './queryKeys';

/**
 * Opening the radar needs the profile, the sources, the notifications, the matches and their counts. The
 * free server spends more on taking five requests than on reading the data, so whatever is out of date on
 * this device is asked for in one (GET /opening). The screens still ask for their own piece as before; the
 * first of each finds it here. A server without that address answers 404 and every piece is asked for on
 * its own.
 */
type Piece = 'profile' | 'sources' | 'notifications' | 'matches' | 'stats';
type Answer = Record<string, unknown>;

interface Opening {
  answer: Promise<Answer | null>;
  left: Set<Piece>;
  startedAt: number;
  days: number;
  /** Stands for the matches this device still had when it asked. */
  seen: string | undefined;
}

/** Past this a piece nobody took is old news. */
const TAKE_WITHIN_MS = 60_000;
/** How long each piece stays good; the screens use the same (useProfile, RadarPage). */
export const FRESH_MS = { profile: 15 * 60_000, sources: 30 * 60_000, matches: 5 * 60_000 };
/** The unread count should be right each time the app opens. */
const NOTIFICATIONS_FRESH_MS = 30_000;

let opening: Opening | null = null;

/** The radar shows jobs inside the person's own age limit. */
export const radarDays = (profile: Profile | undefined) =>
  Math.min(365, Math.max(1, profile?.preferences.maxPostingAgeDays ?? 21));

export function startOpening(client: QueryClient, profile: Profile, now = Date.now()) {
  const days = radarDays(profile);
  const good = (key: readonly unknown[], forMs: number) => {
    const state = client.getQueryState(key);
    return state?.data !== undefined && !state.isInvalidated && now - state.dataUpdatedAt < forMs;
  };
  const radar = [...qk.matches.radar(), days];
  const pieces: Piece[] = [];
  if (!good(qk.profile, FRESH_MS.profile)) pieces.push('profile');
  if (!good(qk.sources, FRESH_MS.sources)) pieces.push('sources');
  if (!good(qk.notifications.list, NOTIFICATIONS_FRESH_MS)) pieces.push('notifications');
  if (!good(radar, FRESH_MS.matches) || !good(qk.matches.stats, FRESH_MS.matches))
    pieces.push('matches', 'stats');
  if (pieces.length < 2) return;

  // The tag is worth naming only while the list and counts it stands for are still here.
  const kept = good(qk.matches.tag, Infinity) && good(radar, Infinity) && good(qk.matches.stats, Infinity);
  const seen = kept ? client.getQueryData<string>(qk.matches.tag) : undefined;
  const params = new URLSearchParams({
    parts: pieces.filter((p) => p !== 'stats').join(','),
    days: String(days),
  });
  if (seen) params.set('seen', seen);
  opening = {
    answer: request(`/opening?${params.toString()}`, { schema: z.record(z.string(), z.unknown()) }).catch(
      () => null,
    ),
    left: new Set(pieces),
    startedAt: now,
    days,
    seen,
  };
}

/** Each piece is handed out once; asking again later means asking the server. */
function claim(piece: Piece): Opening | null {
  const current = opening;
  if (!current?.left.delete(piece) || Date.now() - current.startedAt > TAKE_WITHIN_MS) return null;
  return current;
}

function parsed<T>(schema: z.ZodType<T>, value: unknown): T | undefined {
  const result = value === undefined ? undefined : schema.safeParse(value);
  return result?.success ? result.data : undefined;
}

/** The piece from the opening answer if there is one, otherwise whatever `ask` brings. */
export async function fromOpening<T>(
  piece: 'profile' | 'sources' | 'notifications',
  schema: z.ZodType<T>,
  ask: () => Promise<T>,
): Promise<T> {
  const answer = await claim(piece)?.answer;
  return parsed(schema, answer?.[piece]) ?? ask();
}

/**
 * The radar's list or its counts. When nothing changed since the last visit the server says only so, and
 * what this device still has is current.
 */
export async function matchesFromOpening<T>(
  client: QueryClient,
  piece: 'matches' | 'stats',
  key: readonly unknown[],
  days: number,
  schema: z.ZodType<T>,
  ask: () => Promise<T>,
): Promise<T> {
  const mine = claim(piece);
  const answer = mine?.days === days ? await mine.answer : null;
  if (answer) {
    const value = parsed(schema, answer[piece]);
    if (value !== undefined) {
      if (typeof answer.matchesTag === 'string') client.setQueryData(qk.matches.tag, answer.matchesTag);
      return value;
    }
    const known = client.getQueryData<T>(key);
    if (mine?.seen && answer.matchesTag === mine.seen && known !== undefined) return known;
  }
  // This list will be newer than the one the tag stands for.
  forgetTag(client);
  return ask();
}

export function forgetTag(client: QueryClient) {
  client.removeQueries({ queryKey: qk.matches.tag, exact: true });
}

/** Test seam. */
export function resetOpening() {
  opening = null;
}
