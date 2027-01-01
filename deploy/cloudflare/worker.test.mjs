// Run: node --test deploy/cloudflare/
import assert from 'node:assert/strict';
import { once } from 'node:events';
import { createServer } from 'node:http';
import { after, before, beforeEach, mock, test } from 'node:test';
import { CALLS, visitorOf, WRONG_PASSWORDS } from './sign-in-limit.js';
import worker, { SignInLimit } from './worker.js';

const SITE = 'https://site.example';
const HERE = 'https://jobradar.someone.workers.dev';
let server;
let env;
let seen;
let answer;

/** Cloudflare's side of the counters: one object per name, each with a storage of its own. */
function counters() {
  const all = new Map();
  return {
    all,
    idFromName: (name) => name,
    get(name) {
      if (!all.has(name)) {
        const kept = new Map();
        const storage = {
          kv: { get: (key) => structuredClone(kept.get(key)), put: (key, value) => kept.set(key, structuredClone(value)) },
          setAlarm: async (at) => (storage.alarmAt = at),
          deleteAll: async () => kept.clear(),
          kept,
        };
        all.set(name, { storage, object: new SignInLimit({ storage }) });
      }
      return { fetch: (url, init) => all.get(name).object.fetch(new Request(url, init)) };
    },
  };
}

before(async () => {
  server = createServer(async (req, res) => {
    let body = '';
    for await (const part of req) body += part;
    seen.push({ method: req.method, url: req.url, headers: req.headers, body });
    answer(req, res);
  }).listen(0, '127.0.0.1');
  await once(server, 'listening');
  env = { SERVER: `http://127.0.0.1:${server.address().port}`, SITE };
});
after(() => {
  server.closeAllConnections();
  server.close();
});
beforeEach(() => {
  seen = [];
  env.SIGN_INS = counters();
  answer = (_req, res) => res.end('{}');
});

const ask = (path, init = {}) =>
  worker.fetch(new Request(HERE + path, { ...init, ...(init.body ? { duplex: 'half' } : {}) }), env);

test('passes a call on with its token, query and body, and the answer back', async () => {
  answer = (_req, res) => {
    res.writeHead(201, { 'Access-Control-Allow-Origin': SITE, 'X-JobRadar-Busy': 'true', 'Retry-After': '4' });
    res.end('{"ok":true}');
  };
  const res = await ask('/api/auth/refresh?parts=me,matches&days=21', {
    method: 'POST',
    headers: { Authorization: 'Bearer t', 'Content-Type': 'application/json', Origin: SITE },
    body: '{"refreshToken":"r"}',
  });
  assert.equal(res.status, 201);
  assert.deepEqual(await res.json(), { ok: true });
  assert.equal(res.headers.get('Access-Control-Allow-Origin'), SITE);
  assert.equal(res.headers.get('X-JobRadar-Busy'), 'true');
  assert.equal(res.headers.get('Retry-After'), '4');
  assert.equal(seen[0].method, 'POST');
  assert.equal(seen[0].url, '/api/auth/refresh?parts=me,matches&days=21');
  assert.equal(seen[0].headers.authorization, 'Bearer t');
  assert.equal(seen[0].headers.origin, SITE);
  assert.equal(seen[0].body, '{"refreshToken":"r"}');
});

test('drops addresses a visitor made up', async () => {
  await ask('/api/me', {
    headers: { 'X-Forwarded-For': '1.2.3.4', 'X-Real-IP': '1.2.3.4', 'CF-Connecting-IP': '1.2.3.4', Forwarded: 'for=1.2.3.4', 'True-Client-IP': '1.2.3.4' },
  });
  assert.doesNotMatch(JSON.stringify(seen[0].headers), /1\.2\.3\.4/);
});

test('reaches nothing but the API and the health check', async () => {
  for (const path of ['/actuator/env', '/api/../actuator/env', '/api', '/admin', '//other.example/api/x', '/actuator/health/db']) {
    assert.equal((await ask(path)).status, 404, path);
  }
  assert.equal((await ask('/actuator/health', { method: 'POST', body: 'x' })).status, 404);
  assert.equal(seen.length, 0);
  assert.equal((await ask('/actuator/health')).status, 200);
});

test('cannot be pointed at another server', async () => {
  assert.equal((await ask('/api//other.example/x')).status, 404);
  assert.equal((await ask('/api/@other.example/x')).status, 404);
  await ask('/api/x?url=https://other.example');
  await ask('/api/x//other.example');
  assert.deepEqual(
    seen.map((s) => s.url),
    ['/api/x?url=https://other.example', '/api/x//other.example'],
  );
});

test('hands a redirect to the browser instead of following it', async () => {
  answer = (_req, res) => res.writeHead(302, { Location: 'https://other.example/' }).end();
  const res = await ask('/api/applications/gmail/callback?code=1');
  assert.equal(res.status, 302);
  assert.equal(res.headers.get('Location'), 'https://other.example/');
});

test('leaves the bytes of a file alone, both ways', async () => {
  const file = Uint8Array.from({ length: 300_000 }, (_, i) => (i * 7919) % 256);
  const echo = createServer((req, res) => {
    res.writeHead(200, { 'Content-Type': 'application/pdf' });
    req.pipe(res);
  }).listen(0, '127.0.0.1');
  await once(echo, 'listening');
  const there = { ...env, SERVER: `http://127.0.0.1:${echo.address().port}` };
  const res = await worker.fetch(new Request(`${HERE}/api/cv`, { method: 'POST', body: file }), there);
  assert.equal(res.headers.get('Content-Type'), 'application/pdf');
  assert.deepEqual(new Uint8Array(await res.arrayBuffer()), file);
  echo.closeAllConnections();
  echo.close();
});

test('sends a live answer on piece by piece', async () => {
  let finish;
  answer = (_req, res) => {
    res.writeHead(200, { 'Content-Type': 'text/event-stream' });
    res.write('data: one\n\n');
    finish = () => res.end('data: two\n\n');
  };
  const reader = (await ask('/api/notifications/stream', { headers: { Accept: 'text/event-stream' } })).body.getReader();
  const text = async () => new TextDecoder().decode((await reader.read()).value);
  assert.equal(await text(), 'data: one\n\n');
  finish();
  assert.equal(await text(), 'data: two\n\n');
});

test('says so, readable for the site alone, when the server does not answer', async () => {
  const nowhere = { ...env, SERVER: 'http://127.0.0.1:1' };
  const from = (Origin) => worker.fetch(new Request(`${HERE}/api/me`, { headers: { Origin } }), nowhere);
  const res = await from(SITE);
  assert.equal(res.status, 502);
  assert.equal(res.headers.get('Access-Control-Allow-Origin'), SITE);
  assert.match((await res.json()).detail, /could not be reached/);
  assert.equal((await from('https://other.example')).headers.get('Access-Control-Allow-Origin'), null);
});

test('the address itself tells whether the connection works', async () => {
  let page = await (await ask('/')).text();
  assert.match(page, /It works/);
  answer = (_req, res) => res.writeHead(503, { 'X-JobRadar-Starting': 'true' }).end();
  page = await (await ask('/')).text();
  assert.match(page, /Almost there[\s\S]*is starting/);
  page = await (await worker.fetch(new Request(`${HERE}/`), { ...env, SERVER: 'http://127.0.0.1:1' })).text();
  assert.match(page, /did not answer Cloudflare/);
});

/** A sign-in from an address; the stand-in server takes the password "right" alone. */
const signIn = (from, password = 'wrong', path = '/api/auth/login') =>
  ask(path, { method: 'POST', headers: { 'CF-Connecting-IP': from, Origin: SITE }, body: password });
const checkPasswords = (req, res) => res.writeHead(seen.at(-1).body === 'right' ? 200 : 401).end('{}');
const statuses = async (times, call) => {
  const all = [];
  for (let i = 0; i < times; i++) all.push((await call(i)).status);
  return all;
};

test("one visitor's wrong passwords pause that visitor and nobody else", async () => {
  answer = checkPasswords;
  const tries = await statuses(60, () => signIn('203.0.113.1'));
  assert.deepEqual(tries, [...Array(WRONG_PASSWORDS).fill(401), ...Array(60 - WRONG_PASSWORDS).fill(429)]);
  assert.equal(seen.length, WRONG_PASSWORDS, 'the server never hears of the rest');
  assert.equal((await signIn('203.0.113.1', 'right')).status, 429);
  assert.equal((await signIn('203.0.113.2', 'right')).status, 200);
});

test('says how long to wait, in words the site can show', async () => {
  answer = checkPasswords;
  await statuses(WRONG_PASSWORDS, () => signIn('203.0.113.1'));
  const res = await signIn('203.0.113.1');
  assert.ok(Number(res.headers.get('Retry-After')) > 800);
  assert.equal(res.headers.get('Access-Control-Allow-Origin'), SITE);
  assert.deepEqual(await res.json(), {
    type: 'too-many-login-attempts',
    title: 'Too many login attempts',
    status: 429,
    detail: 'Too many failed logins. Try again in 15 minutes.',
  });
});

test('a hundred tries at the same moment are still counted one by one', async () => {
  answer = checkPasswords;
  await Promise.all(Array.from({ length: 100 }, () => signIn('203.0.113.1')));
  assert.equal(seen.length, WRONG_PASSWORDS);
});

test('a paused visitor stays signed in where they already are', async () => {
  answer = checkPasswords;
  await statuses(WRONG_PASSWORDS + 1, () => signIn('203.0.113.1'));
  answer = (_req, res) => res.end('{}');
  const from = { 'CF-Connecting-IP': '203.0.113.1' };
  assert.equal((await ask('/api/auth/refresh', { method: 'POST', headers: from, body: '{}' })).status, 200);
  assert.equal((await ask('/api/matches', { headers: { ...from, Authorization: 'Bearer t' } })).status, 200);
});

test('right passwords, a closed door and a full server are not counted as wrong', async () => {
  for (const status of [200, 503, 429, 400]) {
    answer = (_req, res) => res.writeHead(status).end('{}');
    await statuses(4, () => signIn('203.0.113.1'));
  }
  answer = checkPasswords;
  const four = await statuses(4, () => signIn('203.0.113.1'));
  assert.deepEqual(four, [401, 401, 401, 401]);
});

test('a try whose answer never came still counts', async () => {
  const counter = env.SIGN_INS.get('203.0.113.1');
  for (let i = 0; i < WRONG_PASSWORDS; i++) await counter.fetch('https://counter/sign-in', { method: 'POST' });
  assert.equal((await signIn('203.0.113.1')).status, 429);
  assert.equal(seen.length, 0);
});

test('a sign-in spelt another way is counted or refused', async () => {
  answer = checkPasswords;
  const count = await statuses(WRONG_PASSWORDS, () => signIn('203.0.113.1', 'wrong', '/api/auth/login/'));
  assert.ok(count.every((status) => status === 401));
  for (const path of ['/api/auth/login', '/api/auth/%6Cogin', '/api/auth//login', '/api/auth/login;a=1', '/api/auth/refresh%2f../login'])
    assert.equal((await signIn('203.0.113.1', 'wrong', path)).status, 429, path);
  for (const path of ['/api/%61uth/login', '/api//auth/login', '/api/auth;a=1/login', '/api/Auth/login'])
    assert.equal((await signIn('203.0.113.1', 'wrong', path)).status, 404, path);
});

test('one visitor cannot use up the account calls everybody shares', async () => {
  const from = (address) => (i) =>
    ask(i % 2 ? '/api/auth/refresh' : '/api/auth/register', { method: 'POST', headers: { 'CF-Connecting-IP': address }, body: '{}' });
  const calls = await statuses(CALLS + 10, from('203.0.113.1'));
  assert.equal(calls.filter((status) => status === 200).length, CALLS);
  assert.equal(calls.at(-1), 429);
  assert.equal((await from('203.0.113.2')(0)).status, 200);
});

test('the pause ends by itself, and the counter forgets the visitor', async () => {
  answer = checkPasswords;
  mock.timers.enable({ apis: ['Date'], now: Date.now() });
  try {
    await statuses(WRONG_PASSWORDS + 1, () => signIn('203.0.113.1'));
    mock.timers.tick(14 * 60_000);
    assert.equal((await signIn('203.0.113.1', 'right')).status, 429);
    mock.timers.tick(60_001);
    const { storage, object } = env.SIGN_INS.all.get('203.0.113.1');
    assert.ok(storage.alarmAt <= Date.now());
    await object.alarm();
    assert.equal(storage.kept.size, 0);
    assert.equal((await signIn('203.0.113.1', 'right')).status, 200);
  } finally {
    mock.timers.reset();
  }
});

test('without its counter the route still lets people sign in', async () => {
  answer = checkPasswords;
  env.SIGN_INS = { idFromName: (name) => name, get: () => ({ fetch: async () => { throw new Error('over the daily limit'); } }) };
  assert.equal((await signIn('203.0.113.1', 'right')).status, 200);
});

test('an IPv6 home counts as one visitor', () => {
  const who = (address) => visitorOf(new Request(HERE, { headers: { 'CF-Connecting-IP': address } }));
  assert.equal(who('2001:db8:0:12:aaaa::1'), '2001:db8:0:12::');
  assert.equal(who('2001:0DB8:0000:0012:1:2:3:4'), '2001:db8:0:12::');
  assert.equal(who('2001:db8::1'), '2001:db8:0:0::');
  assert.equal(who('::1'), '0:0:0:0::');
  assert.equal(who('203.0.113.1'), '203.0.113.1');
});

test('names the visitor to the server only with the key, and never a visitor of their own making', async () => {
  const headers = { 'CF-Connecting-IP': '203.0.113.1', 'X-JobRadar-Visitor': '1.2.3.4', 'X-JobRadar-Route-Key': 'guess' };
  await ask('/api/me', { headers });
  assert.equal(seen[0].headers['x-jobradar-visitor'], undefined);
  assert.equal(seen[0].headers['x-jobradar-route-key'], undefined);
  await worker.fetch(new Request(`${HERE}/api/me`, { headers }), { ...env, ROUTE_KEY: 'k'.repeat(32) });
  assert.equal(seen[1].headers['x-jobradar-visitor'], '203.0.113.1');
  assert.equal(seen[1].headers['x-jobradar-route-key'], 'k'.repeat(32));
});
