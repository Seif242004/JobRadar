/**
 * Passes the website's API calls on to JobRadar's server. Since 29 December 2026 connections from Egypt to
 * onrender.com fail, while the server itself answers everyone else; this Worker answers from Cloudflare's
 * network instead and asks the server from there.
 *
 * It is a door, not an open proxy: it knows one server (SERVER in wrangler.jsonc) and lets through only what the
 * website uses. It keeps nothing: answers are streamed through as they come, never cached and never logged.
 * Sign-in and permissions stay where they were, in the server. Only the limits on signing in are counted here as
 * well, per visitor: see sign-in-limit.js.
 *
 * Opening the Worker's own address shows whether the phone in your hand reaches it, and whether it reaches the
 * server. See README.md for the setup.
 */

import { countCall, visitorOf } from './sign-in-limit.js';

export { SignInLimit } from './sign-in-limit.js';

const METHODS = new Set(['GET', 'HEAD', 'POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS']);
const HEALTH = '/actuator/health';
/** Marks what came through here, so the site's publishing can tell this address from any other. */
const ROUTE = 'X-JobRadar-Route';

/** What a visitor could write to pass for somebody else, or what only Cloudflare's own side needs. */
const DROPPED = /^(cf-|x-forwarded-|x-real-ip$|true-client-ip$|forwarded$|x-jobradar-visitor$|x-jobradar-route-key$)/i;

/** The API's own addresses. A sign-in spelt another way ("/api/%61uth/login") would pass the limits uncounted. */
const API = /^\/api\/[a-z][a-z-]*(\/|$)/;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === '/' && request.method === 'GET') return checkPage(env);
    // The address is already tidied here, so "/api/../secret" has become "/secret" and is refused.
    const known = API.test(url.pathname) || (url.pathname === HEALTH && request.method === 'GET');
    if (!known || !METHODS.has(request.method)) return problem(request, env, 404, 'Not found', 'Nothing here.');
    const count = await countCall(request, env, url.pathname);
    if (count?.tooManyTries)
      return wait(request, env, count.tooManyTries, 'too-many-login-attempts', 'Too many login attempts', 'Too many failed logins.');
    if (count?.tooManyCalls)
      return wait(request, env, count.tooManyCalls, 'rate-limited', 'Too many requests', 'Too many tries in a row.');
    return passOn(request, env, url, count);
  },
};

async function passOn(request, env, url, count) {
  const headers = new Headers();
  for (const [name, value] of request.headers) if (!DROPPED.test(name)) headers.append(name, value);
  // With the same key on both sides the server believes this Worker, and counts per visitor too.
  if (env.ROUTE_KEY) {
    headers.set('X-JobRadar-Visitor', visitorOf(request));
    headers.set('X-JobRadar-Route-Key', env.ROUTE_KEY);
  }
  let answer;
  try {
    answer = await fetch(new URL(url.pathname + url.search, env.SERVER), {
      method: request.method,
      headers,
      body: request.body,
      // A redirect is for the browser to follow, never for this Worker: it must not end up at another server.
      redirect: 'manual',
      cache: 'no-store',
      // Node asks for this when a body is a stream; Cloudflare does not mind it.
      duplex: 'half',
    });
  } catch {
    await count?.answered(502);
    return problem(request, env, 502, 'The server did not answer', 'JobRadar could not be reached just now. Try again in a moment.');
  }
  await count?.answered(answer.status);
  // The body goes through as it arrives, which live notifications and the Copilot's replies need.
  const passed = new Response(answer.body, answer);
  passed.headers.set(ROUTE, 'cloudflare');
  return passed;
}

/** Says how long to wait, the way the server does. */
function wait(request, env, ms, type, title, detail) {
  const minutes = Math.ceil(ms / 60_000);
  const answer = problem(request, env, 429, title, `${detail} Try again in ${minutes} minute${minutes === 1 ? '' : 's'}.`, type);
  answer.headers.set('Retry-After', String(Math.ceil(ms / 1000)));
  answer.headers.set('Access-Control-Expose-Headers', 'Retry-After');
  return answer;
}

/** An answer of the Worker's own, which the website may read like the server's. */
function problem(request, env, status, title, detail, type = 'about:blank') {
  const headers = new Headers({
    'Content-Type': 'application/problem+json',
    'Cache-Control': 'no-store',
    Vary: 'Origin',
    [ROUTE]: 'cloudflare',
  });
  if (request.headers.get('Origin') === env.SITE) {
    headers.set('Access-Control-Allow-Origin', env.SITE);
    headers.set('Access-Control-Allow-Credentials', 'true');
  }
  return new Response(JSON.stringify({ type, title, status, detail }), { status, headers });
}

async function checkPage(env) {
  const [works, line] = await serverState(env);
  const html = `<!doctype html>
<html lang="en">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>JobRadar connection</title>
<style>
  :root { color-scheme: dark light; font: 17px/1.5 system-ui, sans-serif; }
  body { max-width: 30rem; margin: 15vh auto 0; padding: 0 1.25rem; }
  h1 { font-size: 1.5rem; }
</style>
<h1>${works ? 'It works' : 'Almost there'}</h1>
<p>Your phone reached JobRadar's Cloudflare address.</p>
<p>${line}</p>
</html>
`;
  return new Response(html, {
    headers: {
      'Content-Type': 'text/html; charset=utf-8',
      'Cache-Control': 'no-store',
      'Content-Security-Policy': "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'",
      'X-Content-Type-Options': 'nosniff',
      [ROUTE]: 'cloudflare',
    },
  });
}

async function serverState(env) {
  try {
    const answer = await fetch(new URL(HEALTH, env.SERVER), {
      redirect: 'manual',
      cache: 'no-store',
      signal: AbortSignal.timeout(20_000),
    });
    await answer.body?.cancel();
    if (answer.ok) return [true, 'Cloudflare reached the JobRadar server too, and it answers.'];
    if (answer.headers.get('X-JobRadar-Starting') === 'true')
      return [false, 'The JobRadar server is starting. Load this page again in a few minutes.'];
    return [false, `The JobRadar server answered with an error (${answer.status}). Load this page again in a few minutes.`];
  } catch {
    return [false, 'The JobRadar server did not answer Cloudflare. Load this page again in a few minutes.'];
  }
}
