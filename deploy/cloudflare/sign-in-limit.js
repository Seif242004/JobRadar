/**
 * Counts each visitor's own sign-ins, so that one person's wrong passwords never pause signing in for the rest.
 *
 * The server sees everybody who comes through this Worker at Cloudflare's address. It pauses sign-in for an
 * address after 50 wrong passwords in 15 minutes, and lets an address make about 100 account calls a minute, so
 * one visitor has to be stopped here well before that.
 *
 * Cloudflare's ready-made limiter looks at 60 seconds at most and counts in each of its locations apart, which a
 * patient visitor walks past. A Durable Object is one small counter per visitor, the same one from everywhere.
 */

/** Wrong passwords one visitor gets. A mobile network can put many people behind one address, so not too few. */
export const WRONG_PASSWORDS = 10;
const WRONG_WINDOW = 15 * 60_000;
/** Calls about the account (signing in, staying signed in, signing up) one visitor gets in a minute. */
export const CALLS = 20;
const CALL_WINDOW = 60_000;

/** One visitor's counter. Cloudflare runs a single copy of it, and it forgets everything after 15 quiet minutes. */
export class SignInLimit {
  constructor(state) {
    this.storage = state.storage;
  }

  // Nothing here waits between reading and writing, so a hundred tries at once are still counted one by one.
  async fetch(request) {
    const { pathname, searchParams } = new URL(request.url);
    const now = Date.now();
    const seen = this.storage.kv.get('seen') ?? { calls: [], tries: [] };
    const calls = seen.calls.filter((at) => at > now - CALL_WINDOW);
    const tries = seen.tries.filter((one) => one.at > now - WRONG_WINDOW);

    if (pathname === '/was-right') {
      this.storage.kv.put('seen', { calls, tries: tries.filter((one) => one.id !== searchParams.get('id')) });
      return Response.json({});
    }

    const signIn = pathname === '/sign-in';
    const tooManyTries = signIn && tries.length >= WRONG_PASSWORDS ? tries[0].at + WRONG_WINDOW - now : 0;
    const tooManyCalls = calls.length >= CALLS ? calls[0] + CALL_WINDOW - now : 0;
    // A visitor who has to wait costs no write, and the wait doesn't grow by asking again.
    if (tooManyTries || tooManyCalls) return Response.json({ tooManyTries, tooManyCalls });

    const id = crypto.randomUUID();
    calls.push(now);
    // A try counts as wrong until the server says otherwise, so hanging up early doesn't hide it.
    if (signIn) tries.push({ id, at: now });
    this.storage.kv.put('seen', { calls, tries });
    await this.storage.setAlarm(now + WRONG_WINDOW);
    return Response.json({ id });
  }

  async alarm() {
    await this.storage.deleteAll();
  }
}

/**
 * Who a call comes from, by the address Cloudflare itself saw; what a visitor writes in a header can't change it.
 * One home or phone has a whole IPv6 /64 (the first four groups) to itself, so that counts as one visitor.
 */
export function visitorOf(request) {
  const address = request.headers.get('CF-Connecting-IP') ?? '';
  if (!address.includes(':')) return address || 'unknown';
  const [front, back] = address.toLowerCase().split('::');
  const groups = front ? front.split(':') : [];
  if (back !== undefined) {
    const end = back ? back.split(':') : [];
    while (groups.length + end.length < 8) groups.push('0');
    groups.push(...end);
  }
  return `${groups.slice(0, 4).map((group) => parseInt(group, 16).toString(16)).join(':')}::`;
}

const NO_PASSWORD = new Set(['/api/auth/refresh', '/api/auth/logout', '/api/auth/register']);

/** Whether the server would count this call, and whether it can be a wrong password. */
function kindOf(request, pathname) {
  if (!pathname.startsWith('/api/auth/')) return null;
  // The browser's own question before a call; the server answers it without counting.
  const question =
    request.method === 'OPTIONS' && request.headers.has('Origin') && request.headers.has('Access-Control-Request-Method');
  if (question) return null;
  // Everything not known to be harmless counts as a try at a password, however its address is spelt.
  return request.method === 'POST' && !NO_PASSWORD.has(pathname) ? 'sign-in' : 'call';
}

/**
 * Asks the visitor's counter before a call goes on.
 *
 * @returns null when the call doesn't count, { tooManyTries, tooManyCalls } with the milliseconds to wait, or
 *   { answered } to be told the server's status
 */
export async function countCall(request, env, pathname) {
  const kind = kindOf(request, pathname);
  if (!kind) return null;
  try {
    const counter = env.SIGN_INS.get(env.SIGN_INS.idFromName(visitorOf(request)));
    const count = await (await counter.fetch(`https://counter/${kind}`, { method: 'POST' })).json();
    if (!count.id) return count;
    return {
      async answered(status) {
        if (kind !== 'sign-in' || status === 401) return;
        await counter.fetch(`https://counter/was-right?id=${count.id}`, { method: 'POST' }).catch(() => {});
      },
    };
  } catch {
    // Without the counter people can still sign in, and the server's own limits still hold.
    return null;
  }
}
