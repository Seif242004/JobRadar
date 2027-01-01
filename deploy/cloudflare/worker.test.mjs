// Run: node --test deploy/cloudflare/
import assert from 'node:assert/strict';
import { once } from 'node:events';
import { createServer } from 'node:http';
import { after, before, beforeEach, test } from 'node:test';
import worker from './worker.js';

const SITE = 'https://site.example';
const HERE = 'https://jobradar.someone.workers.dev';
let server;
let env;
let seen;
let answer;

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
  await ask('/api//other.example/x');
  await ask('/api/@other.example/x');
  await ask('/api/x?url=https://other.example');
  assert.deepEqual(
    seen.map((s) => s.url),
    ['/api//other.example/x', '/api/@other.example/x', '/api/x?url=https://other.example'],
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
